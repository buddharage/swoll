// Tool names and argument shapes match the in-app Coach tools where they overlap.
import type { McpServer } from 'npm:@modelcontextprotocol/server@^2.0.0'
import { z } from 'npm:zod@^4.3.6'

import { ACTIVITY_MET, estimateKcal } from './calories.ts'
import { startingLoad } from './starting_load.ts'

// deno-lint-ignore no-explicit-any
type Db = any

const LB_PER_KG = 2.2046226218
const LOCATIONS = ['GYM', 'HOME', 'BODYWEIGHT'] as const
const EQUIPMENT = ['BARBELL', 'SQUAT_RACK', 'BENCH', 'DUMBBELL', 'KETTLEBELL', 'CABLE', 'MACHINE', 'PULL_UP_BAR', 'RESISTANCE_BAND', 'DIP_STATION', 'MAT'] as const
// Labels match ActivityType in the app, which names a logged class after its label.
const ACTIVITY_LABELS = { YOGA: 'Yoga', CYCLING: 'Cycling / spin', PILATES: 'Pilates', HIIT: 'HIIT / bootcamp', RUNNING: 'Running', WALKING: 'Walking', SWIMMING: 'Swimming', DANCE: 'Dance', BOXING: 'Boxing / kickboxing', OTHER: 'Other' } as const
const ACTIVITIES = Object.keys(ACTIVITY_LABELS) as [keyof typeof ACTIVITY_LABELS, ...(keyof typeof ACTIVITY_LABELS)[]]
if (ACTIVITIES.some((a) => !(a in ACTIVITY_MET))) throw new Error('Every activity needs a MET value')
// Matches EquipmentDefaults in the app: a location with no saved row uses these.
const DEFAULT_EQUIPMENT: Record<string, readonly string[]> = { GYM: EQUIPMENT, HOME: ['DUMBBELL', 'BENCH', 'PULL_UP_BAR', 'RESISTANCE_BAND', 'MAT'], BODYWEIGHT: [] }
// Mirrors WarmupRoutines in the app; shown when the profile has no saved warm-up for a location.
const DEFAULT_WARMUP: Record<'GYM' | 'HOME', { name: string; seconds: number; cue: string }[]> = {
  GYM: [
    { name: 'Easy cycling', seconds: 120, cue: 'Stationary bike, light resistance. Easy enough to chat.' },
    { name: 'Steady cycling', seconds: 120, cue: 'Add a little resistance. Breathing harder, still in control.' },
    { name: 'Cycling pick-ups', seconds: 60, cue: 'Alternate 15 seconds a bit faster with 15 seconds easy.' },
  ],
  HOME: [
    { name: 'Marching or easy jumping jacks', seconds: 60, cue: 'Get your heart rate up gently; swing your arms.' },
    { name: 'Arm circles', seconds: 30, cue: 'Small to big circles, both directions.' },
    { name: 'Bodyweight squats', seconds: 45, cue: 'Slow and deep, heels down, chest up.' },
    { name: 'Hip hinges', seconds: 45, cue: 'Hands on hips, push hips back with soft knees, stand tall.' },
    { name: 'Reverse lunges', seconds: 45, cue: 'Alternate legs, step back softly.' },
    { name: 'Inchworms', seconds: 45, cue: 'Walk your hands out to a push-up position and back; bend your knees as much as you need.' },
    { name: 'Glute bridges', seconds: 30, cue: 'Squeeze at the top for a second each rep.' },
  ],
}
// Same limits as WarmupRoutines.validate in the app.
const warmupSchema = z.array(z.object({
  name: z.string().min(1).max(80), seconds: z.number().int().min(10).max(600), cue: z.string().max(200),
})).min(1).max(12)
const SYNC_NOTE = 'It reaches the phone on the next sync.'
const LIVE_NOTE = 'The phone shows it within about 15 seconds while the app is open.'
const PATTERNS = ['HORIZONTAL_PUSH', 'VERTICAL_PUSH', 'HORIZONTAL_PULL', 'VERTICAL_PULL', 'SQUAT', 'HINGE', 'SINGLE_LEG', 'CORE', 'CARRY', 'ISOLATION'] as const

const text = (v: unknown) => ({ content: [{ type: 'text' as const, text: typeof v === 'string' ? v : JSON.stringify(v, null, 1) }] })
const fail = (e: { message: string } | null) => { if (e) throw new Error(e.message) }
const round1 = (v: number) => Math.round(v * 10) / 10

async function units(db: Db): Promise<'LB' | 'KG'> {
  const { data } = await db.from('swoll_user_profile').select('units').eq('id', 'profile').maybeSingle()
  return data?.units === 'KG' ? 'KG' : 'LB'
}
const toUser = (kg: number, u: string) => round1(u === 'LB' ? kg * LB_PER_KG : kg)
const toKg = (v: number, u: string) => (u === 'LB' ? v / LB_PER_KG : v)

async function library(db: Db) {
  const { data, error } = await db.from('swoll_exercises').select('id, name, pattern, primary_muscles, secondary_muscles, equipment, load_type, joint_friendly, rep_range_low, rep_range_high, start_weight_kg')
  fail(error)
  return new Map<string, Db>((data ?? []).map((e: Db) => [e.id, e]))
}

async function assertExercises(db: Db, ids: string[]) {
  const lib = await library(db)
  const unknown = [...new Set(ids)].filter((id) => !lib.has(id))
  if (unknown.length) throw new Error(`Unknown exercise_id: ${unknown.join(', ')}. Use search_exercises.`)
  return lib
}

const STAMPED_TABLES = ['swoll_user_profile', 'swoll_location_equipment', 'swoll_programs', 'swoll_program_days', 'swoll_program_slots',
  'swoll_workout_sessions', 'swoll_session_exercises', 'swoll_set_logs', 'swoll_readiness_checkins', 'swoll_daily_recovery', 'swoll_health_days']

/**
 * updated_at for a write: now, or just past the newest stamp the phone has pushed if its clock runs ahead of ours.
 * The phone pulls rows newer than the newest stamp it has seen, and keeps its own row unless ours is newer, so a
 * plain server time behind the phone's clock would never arrive.
 */
async function clock(db: Db): Promise<number> {
  const newest = await Promise.all(STAMPED_TABLES.map(async (t) => {
    const { data, error } = await db.from(t).select('updated_at').order('updated_at', { ascending: false }).limit(1)
    fail(error)
    return data?.[0]?.updated_at ?? 0
  }))
  return Math.max(Date.now(), ...newest.map((n: number) => n + 1))
}

export const SERVER_INSTRUCTIONS = "Swoll is a beginner's strength-training app. Every program you write and every workout change you make must fit the user's age, sex and body weight, which get_profile, get_program and get_workout return in a client block. If any of them is unknown, ask the user before designing a program."
export const CLIENT_RULE = "Fit it to the user's age, sex and body weight (the client block in get_profile, get_program and get_workout). If any of them is unknown, ask the user before designing a program."

/**
 * Age, sex, weight and height as the app uses them. Weight is the latest Health Connect weigh-in synced in the last
 * 90 days, falling back to the profile value, the same rule as HealthRepository.currentWeightKg in the app.
 * Body fat and BMI are context only, so they never go in `unknown`.
 */
async function client(db: Db) {
  const today = Math.floor(Date.now() / 86400000)
  const [{ data: p, error }, { data: weighIn, error: e2 }, { data: fat, error: e3 }] = await Promise.all([
    db.from('swoll_user_profile').select('units, birth_date, birth_year, sex, height_cm, body_weight_kg, injuries').eq('id', 'profile').maybeSingle(),
    db.from('swoll_daily_recovery').select('weight_kg').not('weight_kg', 'is', null).is('deleted_at', null)
      .gte('epoch_day', today - 90).order('epoch_day', { ascending: false }).limit(1),
    db.from('swoll_health_days').select('body_fat_pct:data->body_fat_pct').not('data->body_fat_pct', 'is', null).is('deleted_at', null)
      .gte('epoch_day', today - 90).order('epoch_day', { ascending: false }).limit(1),
  ])
  fail(error); fail(e2); fail(e3)
  const u = p?.units === 'KG' ? 'KG' : 'LB'
  const lb = u === 'LB'
  const hcKg: number | null = weighIn?.[0]?.weight_kg ?? null
  const weightKg: number | null = hcKg ?? p?.body_weight_kg ?? null
  let age: number | null = null
  if (p?.birth_date) {
    const b = new Date(`${p.birth_date}T00:00:00Z`), n = new Date()
    age = n.getUTCFullYear() - b.getUTCFullYear() - (n.getUTCMonth() < b.getUTCMonth() || (n.getUTCMonth() === b.getUTCMonth() && n.getUTCDate() < b.getUTCDate()) ? 1 : 0)
  } else if (p?.birth_year != null) age = new Date().getUTCFullYear() - p.birth_year
  const heightCm: number | null = p?.height_cm ?? null
  const bodyFatPct: number | null = fat?.[0]?.body_fat_pct ?? null
  const bmi = weightKg != null && heightCm != null && heightCm > 0 ? round1(weightKg / (heightCm / 100) ** 2) : null
  const sex: string | null = p?.sex ?? null
  const unknown = [age == null && 'age', sex == null && 'sex', weightKg == null && 'body_weight'].filter(Boolean)
  return {
    age, sex, weightKg, heightCm, lb, notes: (p?.injuries ?? '') as string,
    block: {
      age, sex, body_weight: weightKg == null ? null : toUser(weightKg, u),
      body_weight_source: hcKg != null ? 'Health Connect' : weightKg != null ? 'entered by user' : null,
      [lb ? 'height_inches' : 'height_cm']: heightCm == null ? null : round1(lb ? heightCm / 2.54 : heightCm),
      body_fat_percent: bodyFatPct == null ? null : round1(bodyFatPct), bmi,
      ...(unknown.length ? { unknown } : {}),
      rule: CLIENT_RULE,
    },
  }
}

/** Errors unless the update touched a row: RLS turns a missing or foreign id into zero rows, not an error. */
async function updated(q: Promise<{ data: unknown[] | null; error: { message: string } | null }>, what: string) {
  const { data, error } = await q
  fail(error)
  if (!data?.length) throw new Error(`No ${what}`)
}

async function liveRow(db: Db, table: string, id: string, what: string) {
  const { data, error } = await db.from(table).select('*').eq('id', id).is('deleted_at', null).maybeSingle()
  fail(error)
  if (!data) throw new Error(`No ${what} ${id}`)
  return data
}

const day = (ms: number) => new Date(ms).toISOString().slice(0, 10)
/** True for a calendar date that exists: Date.parse rolls 2026-02-30 over to March. */
const realDate = (d: string) => { const t = Date.parse(`${d}T00:00:00Z`); return !isNaN(t) && day(t) === d }
/** Stored as the app serializes WarmupSet: weightKg and reps. */
const warmupSetsSchema = z.array(z.object({
  weight: z.number().min(0).max(2000).describe("Weight in the user's units; 0 for bodyweight"),
  reps: z.number().int().min(1).max(50),
})).max(6).describe('Warm-up sets before the working sets, lightest first. The app plans none on its own; [] removes them.')
const toWarmupRows = (sets: { weight: number, reps: number }[], u: string) =>
  sets.length ? sets.map((w) => ({ weightKg: toKg(w.weight, u), reps: w.reps })) : null
const setText = (s: Db, u: string) => `${toUser(s.weight_kg, u)} x ${s.reps}${s.rpe ? ` @RPE${s.rpe}` : ''}`

/** One workout with the ids every edit needs, in the user's units. */
async function workoutDetail(db: Db, session_id: string) {
  const u = await units(db)
  const s = await liveRow(db, 'swoll_workout_sessions', session_id, 'workout')
  const [{ data: entries, error }, { data: sets, error: e2 }] = await Promise.all([
    db.from('swoll_session_exercises').select('*').eq('session_id', s.id).is('deleted_at', null).order('position'),
    db.from('swoll_set_logs').select('*').eq('session_id', s.id).is('deleted_at', null).order('completed_at'),
  ])
  fail(error); fail(e2)
  const lib = await library(db)
  return text({
    client: (await client(db)).block,
    session_id: s.id, name: s.name, started_at: new Date(s.started_at).toISOString(),
    ...(s.ended_at == null ? { in_progress: true } : { minutes: Math.round((s.ended_at - s.started_at) / 60000) }),
    location: s.location, notes: s.notes, ...(s.activity ? { class: s.activity } : {}),
    ...(s.total_kcal == null ? {} : { estimated_kcal_burned: Math.round(s.total_kcal) }),
    exercises: (entries ?? []).map((e: Db) => ({
      session_exercise_id: e.id, exercise_id: e.exercise_id, name: lib.get(e.exercise_id)?.name ?? e.exercise_id,
      target_sets: e.target_sets, reps: `${e.rep_low}-${e.rep_high}`,
      ...(e.target_weight_kg == null ? {} : { target_weight: toUser(e.target_weight_kg, u) }),
      ...(e.warmup_sets?.length ? { warmup_sets: e.warmup_sets.map((w: Db) => ({ weight: toUser(w.weightKg, u), reps: w.reps })) } : {}),
      sets: (sets ?? []).filter((x: Db) => x.session_exercise_id === e.id).map((x: Db) => ({
        set_id: x.id, weight: toUser(x.weight_kg, u), reps: x.reps, ...(x.rpe == null ? {} : { rpe: x.rpe }), ...(x.is_warmup ? { warmup: true } : {}),
      })),
    })),
  })
}

function mondayMillis(now = new Date()) {
  const d = new Date(now)
  const day = (d.getDay() + 6) % 7
  d.setHours(0, 0, 0, 0)
  d.setDate(d.getDate() - day)
  return d.getTime()
}

export function registerTools(server: McpServer, db: Db) {
  server.registerTool('get_profile', {
    description: "Read the user's Swoll profile: goals, schedule, injuries, units, equipment and warm-up per location, and a client block with age, sex, body weight and height that every program or workout change must fit, plus body fat and BMI for context.",
    inputSchema: z.object({}), annotations: { readOnlyHint: true },
  }, async () => {
    const [{ data: p, error }, { data: eq }] = await Promise.all([
      db.from('swoll_user_profile').select('*').eq('id', 'profile').maybeSingle(),
      db.from('swoll_location_equipment').select('location, equipment').is('deleted_at', null),
    ])
    fail(error)
    if (!p) return text('No profile yet. The user needs to sync from the Swoll app.')
    const saved = new Map((eq ?? []).map((r: Db) => [r.location, r.equipment]))
    return text({
      name: p.name, goals: p.goals, experience: p.experience, days_per_week: p.days_per_week, session_minutes: p.session_minutes,
      injuries: p.injuries, units: p.units.toLowerCase(), current_location: p.current_location,
      birth_date: p.birth_date, client: (await client(db)).block,
      equipment: Object.fromEntries(LOCATIONS.map((l) => [l, saved.get(l) ?? DEFAULT_EQUIPMENT[l]])),
      // Home's warm-up also runs before bodyweight workouts.
      warmups: {
        GYM: { source: p.gym_warmup ? 'saved' : 'built-in', drills: p.gym_warmup ?? DEFAULT_WARMUP.GYM },
        HOME: { source: p.home_warmup ? 'saved' : 'built-in', drills: p.home_warmup ?? DEFAULT_WARMUP.HOME },
      },
    })
  })

  server.registerTool('get_program', {
    description: 'Read the active training program with day_id and slot_id values (needed to edit it).',
    inputSchema: z.object({}), annotations: { readOnlyHint: true },
  }, async () => {
    const { data: prog, error } = await db.from('swoll_programs').select('*').eq('is_active', true).is('deleted_at', null).maybeSingle()
    fail(error)
    if (!prog) return text('No active program.')
    const { data: days } = await db.from('swoll_program_days').select('*').eq('program_id', prog.id).is('deleted_at', null).order('day_index')
    const dayIds = (days ?? []).map((d: Db) => d.id)
    const { data: slots } = await db.from('swoll_program_slots').select('*').in('day_id', dayIds).is('deleted_at', null).order('position')
    const lib = await library(db)
    return text({
      client: (await client(db)).block,
      name: prog.name, weeks: prog.weeks, description: prog.description,
      days: (days ?? []).map((d: Db) => ({
        day_id: d.id, name: d.name, focus: d.focus,
        slots: (slots ?? []).filter((s: Db) => s.day_id === d.id).map((s: Db) => ({
          slot_id: s.id, exercise_id: s.exercise_id, name: lib.get(s.exercise_id)?.name ?? s.exercise_id,
          sets: s.sets, rep_low: s.rep_low, rep_high: s.rep_high, notes: s.notes,
        })),
      })),
    })
  })

  server.registerTool('list_workouts', {
    description: 'List finished workouts and classes, newest first, with session_id and sets per exercise. Use get_workout for the ids needed to edit one.',
    inputSchema: z.object({ limit: z.number().int().min(1).max(50).default(10) }), annotations: { readOnlyHint: true },
  }, async ({ limit }) => {
    const u = await units(db)
    const { data: sessions, error } = await db.from('swoll_workout_sessions').select('*').not('ended_at', 'is', null).is('deleted_at', null).order('started_at', { ascending: false }).limit(limit)
    fail(error)
    const ids = (sessions ?? []).map((s: Db) => s.id)
    const { data: sets } = await db.from('swoll_set_logs').select('*').in('session_id', ids).is('deleted_at', null).order('completed_at')
    const lib = await library(db)
    return text((sessions ?? []).map((s: Db) => ({
      session_id: s.id, date: day(s.started_at), name: s.name, location: s.location,
      minutes: Math.round((s.ended_at - s.started_at) / 60000),
      ...(s.activity ? { class: s.activity } : {}), ...(s.notes ? { notes: s.notes } : {}),
      ...(s.total_kcal == null ? {} : { estimated_kcal_burned: Math.round(s.total_kcal) }),
      exercises: Object.entries(
        (sets ?? []).filter((x: Db) => x.session_id === s.id && !x.is_warmup)
          .reduce((acc: Record<string, string[]>, x: Db) => {
            const name = lib.get(x.exercise_id)?.name ?? x.exercise_id
            ;(acc[name] ??= []).push(setText(x, u))
            return acc
          }, {}),
      ).map(([name, s]) => ({ name, sets: s })),
    })))
  })

  server.registerTool('get_exercise_history', {
    description: 'Read recent working sets for one exercise, newest session first, in the user\'s units.',
    inputSchema: z.object({ exercise_id: z.string(), limit_sessions: z.number().int().min(1).max(20).default(5) }),
    annotations: { readOnlyHint: true },
  }, async ({ exercise_id, limit_sessions }) => {
    const u = await units(db)
    const { data, error } = await db.from('swoll_set_logs').select('session_id, weight_kg, reps, rpe, completed_at').eq('exercise_id', exercise_id).eq('is_warmup', false).is('deleted_at', null).order('completed_at', { ascending: false }).limit(200)
    fail(error)
    const bySession = new Map<string, Db[]>()
    for (const s of data ?? []) (bySession.get(s.session_id) ?? bySession.set(s.session_id, []).get(s.session_id)!).push(s)
    return text([...bySession.values()].slice(0, limit_sessions).map((sets) => ({
      date: new Date(sets[0].completed_at).toISOString().slice(0, 10),
      sets: sets.reverse().map((s: Db) => `${toUser(s.weight_kg, u)} x ${s.reps}${s.rpe ? ` @RPE${s.rpe}` : ''}`),
    })))
  })

  server.registerTool('get_personal_records', {
    description: 'Read the heaviest set and most reps ever logged for each exercise.',
    inputSchema: z.object({}), annotations: { readOnlyHint: true },
  }, async () => {
    const u = await units(db)
    const { data, error } = await db.from('swoll_set_logs').select('exercise_id, weight_kg, reps').eq('is_warmup', false).is('deleted_at', null)
    fail(error)
    const lib = await library(db)
    const best = new Map<string, { w: Db; r: Db }>()
    for (const s of data ?? []) {
      const b = best.get(s.exercise_id)
      if (!b) { best.set(s.exercise_id, { w: s, r: s }); continue }
      if (s.weight_kg > b.w.weight_kg || (s.weight_kg === b.w.weight_kg && s.reps > b.w.reps)) b.w = s
      if (s.reps > b.r.reps) b.r = s
    }
    return text([...best.entries()].map(([id, b]) => ({
      exercise: lib.get(id)?.name ?? id,
      heaviest: `${toUser(b.w.weight_kg, u)} x ${b.w.reps}`, most_reps: `${b.r.reps} @ ${toUser(b.r.weight_kg, u)}`,
    })))
  })

  server.registerTool('get_weekly_volume', {
    description: "This week's working sets per muscle (primary counts 1, secondary 0.5) with UNDER (<6) / OK / OVER (>20) flags.",
    inputSchema: z.object({}), annotations: { readOnlyHint: true },
  }, async () => {
    const { data, error } = await db.from('swoll_set_logs').select('exercise_id').eq('is_warmup', false).is('deleted_at', null).gte('completed_at', mondayMillis())
    fail(error)
    const lib = await library(db)
    const totals: Record<string, number> = {}
    for (const s of data ?? []) {
      const e = lib.get(s.exercise_id)
      if (!e) continue
      for (const m of e.primary_muscles) totals[m] = (totals[m] ?? 0) + 1
      for (const m of e.secondary_muscles) totals[m] = (totals[m] ?? 0) + 0.5
    }
    return text(Object.entries(totals).sort((a, b) => b[1] - a[1]).map(([muscle, sets]) => ({
      muscle, sets, status: sets < 6 ? 'UNDER' : sets > 20 ? 'OVER' : 'OK',
    })))
  })

  server.registerTool('get_recovery', {
    description: 'Read daily recovery summaries synced from Health Connect (sleep, resting HR, HRV, average HR, steps, weight). For everything else Health Connect has, use get_health.',
    inputSchema: z.object({ days: z.number().int().min(1).max(90).default(14) }), annotations: { readOnlyHint: true },
  }, async ({ days }) => {
    const { data, error } = await db.from('swoll_daily_recovery').select('id, sleep_minutes, resting_heart_rate, hrv_rmssd_ms, avg_heart_rate, steps, weight_kg').is('deleted_at', null).order('epoch_day', { ascending: false }).limit(days)
    fail(error)
    return text((data ?? []).map((r: Db) => ({ date: r.id, ...r, id: undefined })))
  })

  server.registerTool('get_health', {
    description: 'Read everything Health Connect has per day, newest first: activity and calories, distance, heart rate, HRV, SpO2, respiratory rate, blood pressure and glucose, temperature, sleep, weight and body composition, VO2 max, food and water, and workouts logged by other apps. Keys carry their units; a missing key means no data that day.',
    inputSchema: z.object({ days: z.number().int().min(1).max(90).default(7) }), annotations: { readOnlyHint: true },
  }, async ({ days }) => {
    const today = Math.floor(Date.now() / 86400000)
    const { data, error } = await db.from('swoll_health_days').select('id, data').is('deleted_at', null)
      .gte('epoch_day', today - days + 1).order('epoch_day', { ascending: false })
    fail(error)
    return text((data ?? []).map((r: Db) => ({ date: r.id, ...r.data })))
  })

  server.registerTool('search_exercises', {
    description: "Search the Swoll exercise library, with each lift's first-session starting weight for this user and how it was set. Only ids returned here are valid in other tools.",
    inputSchema: z.object({
      query: z.string().optional(), pattern: z.enum(PATTERNS).optional(), joint_friendly_only: z.boolean().default(false),
    }), annotations: { readOnlyHint: true },
  }, async ({ query, pattern, joint_friendly_only }) => {
    const lib = await library(db)
    const who = await client(db)
    const q = query?.toLowerCase()
    const u = who.lb ? 'LB' : 'KG'
    return text([...lib.values()]
      .filter((e) => !q || e.name.toLowerCase().includes(q) || e.primary_muscles.some((m: string) => m.toLowerCase().includes(q)))
      .filter((e) => !pattern || e.pattern === pattern)
      .filter((e) => !joint_friendly_only || e.joint_friendly)
      .slice(0, 40)
      .map((e) => {
        const start = startingLoad(e, who.sex, who.weightKg, who.age, who.notes, who.lb)
        return {
          exercise_id: e.id, name: e.name, pattern: e.pattern, equipment: e.equipment, joint_friendly: e.joint_friendly,
          default_reps: `${e.rep_range_low}-${e.rep_range_high}`,
          ...(start.weightKg > 0 ? { starting_weight: toUser(start.weightKg, u), starting_weight_basis: start.basis } : {}),
        }
      }))
  })

  server.registerTool('save_program', {
    description: 'Replace the active Swoll program. Confirm with the user before calling. Use exercise_id values from search_exercises; use gym exercises and the app swaps them for home automatically. The phone picks it up on its next sync.' + ' ' + CLIENT_RULE,
    inputSchema: z.object({
      name: z.string().min(1), description: z.string().default(''), weeks: z.number().int().min(1).max(52),
      days: z.array(z.object({
        name: z.string().min(1), focus: z.string().default(''),
        slots: z.array(z.object({
          exercise_id: z.string(), sets: z.number().int().min(1).max(8),
          rep_low: z.number().int().min(1), rep_high: z.number().int().min(1), notes: z.string().default(''),
        })).min(1).max(12),
      })).min(1).max(7),
    }),
    annotations: { destructiveHint: true },
  }, async (p) => {
    // Validate everything before the first write; there is no transaction across these inserts.
    for (const d of p.days) for (const s of d.slots) if (s.rep_low > s.rep_high) throw new Error(`${s.exercise_id}: rep_low is above rep_high`)
    const lib = await assertExercises(db, p.days.flatMap((d) => d.slots.map((s) => s.exercise_id)))
    const now = await clock(db)
    fail((await db.from('swoll_programs').update({ is_active: false, updated_at: now }).eq('is_active', true)).error)
    const programId = crypto.randomUUID()
    fail((await db.from('swoll_programs').insert({ id: programId, name: p.name, description: p.description, weeks: p.weeks, is_active: true, source: 'COACH', created_at: now, updated_at: now })).error)
    for (const [i, d] of p.days.entries()) {
      const dayId = crypto.randomUUID()
      fail((await db.from('swoll_program_days').insert({ id: dayId, program_id: programId, day_index: i, name: d.name, focus: d.focus, updated_at: now })).error)
      fail((await db.from('swoll_program_slots').insert(d.slots.map((s, pos) => {
        return { id: crypto.randomUUID(), day_id: dayId, position: pos, pattern: lib.get(s.exercise_id).pattern, exercise_id: s.exercise_id, sets: s.sets, rep_low: s.rep_low, rep_high: s.rep_high, notes: s.notes, updated_at: now }
      }))).error)
    }
    const c = (await client(db)).block
    return text({
      result: `Saved and activated "${p.name}". ${SYNC_NOTE}`,
      client: c,
      ...(c.unknown ? { warning: `The program was written without the user's ${c.unknown.join(', ')}. Ask for them and adjust it.` } : {}),
    })
  })

  server.registerTool('edit_program_slot', {
    description: 'Change one slot of the active program (exercise, sets, rep range or cue). Get slot_id from get_program. Only include what changes.' + ' ' + CLIENT_RULE,
    inputSchema: z.object({
      slot_id: z.string(), exercise_id: z.string().optional(), sets: z.number().int().min(1).max(10).optional(),
      rep_low: z.number().int().min(1).optional(), rep_high: z.number().int().min(1).max(100).optional(),
      notes: z.string().describe('Empty string clears it').optional(),
    }),
  }, async ({ slot_id, exercise_id, sets, rep_low, rep_high, notes }) => {
    const slot = await liveRow(db, 'swoll_program_slots', slot_id, 'program slot')
    const patch: Record<string, unknown> = { updated_at: await clock(db) }
    if (exercise_id !== undefined) { const lib = await assertExercises(db, [exercise_id]); patch.exercise_id = exercise_id; patch.pattern = lib.get(exercise_id).pattern }
    if (sets !== undefined) patch.sets = sets
    if (rep_low !== undefined) patch.rep_low = rep_low
    if (rep_high !== undefined) patch.rep_high = rep_high
    if (notes !== undefined) patch.notes = notes
    if ((rep_low ?? slot.rep_low) > (rep_high ?? slot.rep_high)) throw new Error('rep_low is above rep_high')
    await updated(db.from('swoll_program_slots').update(patch).eq('id', slot_id).select('id'), `program slot ${slot_id}`)
    return text(`Slot updated. ${SYNC_NOTE}`)
  })

  server.registerTool('edit_program', {
    description: 'Rename the active program, change its description or its length in weeks. Only include what changes.',
    inputSchema: z.object({ name: z.string().min(1).optional(), description: z.string().optional(), weeks: z.number().int().min(1).max(52).optional() }),
  }, async (p) => {
    const patch: Record<string, unknown> = { updated_at: await clock(db) }
    for (const k of ['name', 'description', 'weeks'] as const) if (p[k] !== undefined) patch[k] = p[k]
    await updated(db.from('swoll_programs').update(patch).eq('is_active', true).is('deleted_at', null).select('id'), 'active program')
    return text(`Program updated. ${SYNC_NOTE}`)
  })

  server.registerTool('edit_program_day', {
    description: 'Rename a program day or change its focus. Get day_id from get_program.',
    inputSchema: z.object({ day_id: z.string(), name: z.string().min(1).optional(), focus: z.string().optional() }),
  }, async ({ day_id, name, focus }) => {
    const patch: Record<string, unknown> = { updated_at: await clock(db) }
    if (name !== undefined) patch.name = name
    if (focus !== undefined) patch.focus = focus
    await updated(db.from('swoll_program_days').update(patch).eq('id', day_id).is('deleted_at', null).select('id'), `program day ${day_id}`)
    return text(`Day updated. ${SYNC_NOTE}`)
  })

  server.registerTool('add_program_slot', {
    description: 'Add an exercise to a program day. To add or remove whole days, use save_program.' + ' ' + CLIENT_RULE,
    inputSchema: z.object({
      day_id: z.string(), exercise_id: z.string(), sets: z.number().int().min(1).max(10),
      rep_low: z.number().int().min(1), rep_high: z.number().int().min(1).max(100), notes: z.string().default(''),
      position: z.number().int().min(0).describe('0-based place in the day; omit to add it last').optional(),
    }),
  }, async (p) => {
    if (p.rep_low > p.rep_high) throw new Error('rep_low is above rep_high')
    await liveRow(db, 'swoll_program_days', p.day_id, 'program day')
    const lib = await assertExercises(db, [p.exercise_id])
    const { data: slots, error } = await db.from('swoll_program_slots').select('id').eq('day_id', p.day_id).is('deleted_at', null).order('position')
    fail(error)
    if ((slots ?? []).length >= 12) throw new Error('A day holds at most 12 exercises')
    const now = await clock(db)
    const id = crypto.randomUUID()
    const ids: string[] = (slots ?? []).map((s: Db) => s.id)
    ids.splice(Math.min(p.position ?? ids.length, ids.length), 0, id)
    fail((await db.from('swoll_program_slots').insert({
      id, day_id: p.day_id, position: ids.indexOf(id), pattern: lib.get(p.exercise_id).pattern, exercise_id: p.exercise_id,
      sets: p.sets, rep_low: p.rep_low, rep_high: p.rep_high, notes: p.notes, updated_at: now,
    })).error)
    for (const [i, sid] of ids.entries()) if (sid !== id) fail((await db.from('swoll_program_slots').update({ position: i, updated_at: now }).eq('id', sid)).error)
    return text(`Added ${lib.get(p.exercise_id).name} as exercise ${ids.indexOf(id) + 1}. ${SYNC_NOTE}`)
  })

  server.registerTool('remove_program_slot', {
    description: 'Remove an exercise from a program day. Get slot_id from get_program. A day keeps at least one exercise.',
    inputSchema: z.object({ slot_id: z.string() }), annotations: { destructiveHint: true },
  }, async ({ slot_id }) => {
    const slot = await liveRow(db, 'swoll_program_slots', slot_id, 'program slot')
    const { data: rest, error } = await db.from('swoll_program_slots').select('id').eq('day_id', slot.day_id).neq('id', slot_id).is('deleted_at', null).order('position')
    fail(error)
    if (!rest?.length) throw new Error("That's the day's only exercise; swap it with edit_program_slot instead")
    const now = await clock(db)
    fail((await db.from('swoll_program_slots').update({ deleted_at: now, updated_at: now }).eq('id', slot_id)).error)
    for (const [i, s] of rest.entries()) fail((await db.from('swoll_program_slots').update({ position: i, updated_at: now }).eq('id', s.id)).error)
    return text(`Removed. ${SYNC_NOTE}`)
  })

  server.registerTool('log_workout', {
    description: "Record a finished workout done away from the phone. Weights are in the user's units; use 0 for bodyweight.",
    inputSchema: z.object({
      date: z.string().describe('YYYY-MM-DD; defaults to today').optional(),
      location: z.enum(LOCATIONS).default('GYM'), name: z.string().default('Workout'),
      duration_minutes: z.number().int().min(1).max(300).default(45),
      exercises: z.array(z.object({
        exercise_id: z.string(),
        sets: z.array(z.object({ weight: z.number().min(0), reps: z.number().int().min(0).max(500), rpe: z.number().int().min(1).max(10).optional() })).min(1),
      })).min(1),
    }),
  }, async (w) => {
    await assertExercises(db, w.exercises.map((e) => e.exercise_id))
    const u = await units(db)
    const now = Date.now()
    const stamp = await clock(db)
    const start = w.date ? new Date(`${w.date}T12:00:00Z`).getTime() : now - w.duration_minutes * 60000
    const sessionId = crypto.randomUUID()
    const who = await client(db)
    const kcal = estimateKcal(w.duration_minutes, who.weightKg, w.location, who.age, who.heightCm, who.sex)
    fail((await db.from('swoll_workout_sessions').insert({ id: sessionId, name: w.name, location: w.location, started_at: start, ended_at: start + w.duration_minutes * 60000, ...kcal, updated_at: stamp })).error)
    let total = 0
    for (const [pos, e] of w.exercises.entries()) {
      const seId = crypto.randomUUID()
      const reps = e.sets.map((s) => s.reps)
      fail((await db.from('swoll_session_exercises').insert({ id: seId, session_id: sessionId, position: pos, exercise_id: e.exercise_id, target_sets: e.sets.length, rep_low: Math.min(...reps), rep_high: Math.max(...reps), updated_at: stamp })).error)
      fail((await db.from('swoll_set_logs').insert(e.sets.map((s, i) => ({
        id: crypto.randomUUID(), session_id: sessionId, session_exercise_id: seId, exercise_id: e.exercise_id, set_index: i,
        weight_kg: toKg(s.weight, u), reps: s.reps, rpe: s.rpe ?? null, completed_at: start + i * 60000, updated_at: stamp,
      })))).error)
      total += e.sets.length
    }
    return text(`Logged ${total} sets across ${w.exercises.length} exercises. They reach the phone on the next sync.`)
  })

  server.registerTool('update_profile', {
    description: "Update the user's profile, equipment and per-location warm-ups. Only include fields that change. Heights and weights are in the user's units (inches or cm, lb or kg) unless units changes in the same call.",
    inputSchema: z.object({
      name: z.string().optional(), goals: z.string().optional(), experience: z.string().optional(),
      days_per_week: z.number().int().min(1).max(7).optional(), session_minutes: z.number().int().min(10).max(180).optional(),
      injuries: z.string().optional(), units: z.enum(['lb', 'kg']).optional(),
      current_location: z.enum(['GYM', 'HOME']).optional(),
      body_weight: z.number().positive().describe('Only used by the app when Health Connect has no weigh-ins').optional(),
      birth_date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/).describe('YYYY-MM-DD').optional(),
      sex: z.enum(['MALE', 'FEMALE']).optional(),
      height: z.number().positive().describe('Inches if the units are lb, centimetres if kg').optional(),
      home_equipment: z.array(z.enum(EQUIPMENT)).describe('Full list at home').optional(),
      gym_equipment: z.array(z.enum(EQUIPMENT)).describe('Full list at the gym').optional(),
      gym_warmup: warmupSchema.describe('Full warm-up shown before every gym workout, replacing the current one').optional(),
      home_warmup: warmupSchema.describe('Full warm-up shown before every home or bodyweight workout, replacing the current one').optional(),
      clear: z.array(z.enum(['birth_date', 'sex', 'height', 'body_weight', 'gym_warmup', 'home_warmup'])).describe('Fields to erase; gym_warmup or home_warmup restores the built-in warm-up').optional(),
    }),
  }, async (p) => {
    const u = p.units ? p.units.toUpperCase() : await units(db)
    const lb = u === 'LB'
    const now = await clock(db)
    const patch: Record<string, unknown> = { updated_at: now }
    for (const k of ['name', 'goals', 'experience', 'days_per_week', 'session_minutes', 'injuries', 'current_location', 'sex'] as const) if (p[k] !== undefined) patch[k] = p[k]
    if (p.units !== undefined) patch.units = u
    for (const k of ['gym_warmup', 'home_warmup'] as const) {
      const d = p[k]
      if (d === undefined) continue
      const total = d.reduce((a, x) => a + x.seconds, 0)
      if (total < 60 || total > 1200) throw new Error(`${k} should total 1 to 20 minutes`)
      patch[k] = d
    }
    if (p.body_weight !== undefined) {
      if (!(lb ? p.body_weight >= 50 && p.body_weight <= 700 : p.body_weight >= 20 && p.body_weight <= 320)) throw new Error(`body_weight looks out of range for ${u.toLowerCase()}`)
      patch.body_weight_kg = toKg(p.body_weight, u)
    }
    if (p.height !== undefined) {
      if (!(lb ? p.height >= 36 && p.height <= 96 : p.height >= 90 && p.height <= 245)) throw new Error(lb ? 'height is in inches (36 to 96)' : 'height is in cm (90 to 245)')
      patch.height_cm = lb ? p.height * 2.54 : p.height
    }
    if (p.birth_date !== undefined) {
      const d = new Date(`${p.birth_date}T00:00:00Z`)
      const age = (now - d.getTime()) / (365.25 * 86400000)
      if (!realDate(p.birth_date) || age < 10 || age > 100) throw new Error('birth_date gives an age outside 10 to 100')
      patch.birth_date = p.birth_date
      patch.birth_year = d.getUTCFullYear()
    }
    for (const f of p.clear ?? []) {
      if (f === 'birth_date') { patch.birth_date = null; patch.birth_year = null }
      if (f === 'sex') patch.sex = null
      if (f === 'height') patch.height_cm = null
      if (f === 'body_weight') patch.body_weight_kg = null
      if (f === 'gym_warmup') patch.gym_warmup = null
      if (f === 'home_warmup') patch.home_warmup = null
    }
    await updated(db.from('swoll_user_profile').update(patch).eq('id', 'profile').select('id'), 'profile yet. Sync from the Swoll app first')
    for (const [loc, list] of [['HOME', p.home_equipment], ['GYM', p.gym_equipment]] as const) {
      if (list === undefined) continue
      // The app keys each location's row by the location name.
      fail((await db.from('swoll_location_equipment').upsert(
        { id: loc, location: loc, equipment: [...new Set(list)], updated_at: now, deleted_at: null }, { onConflict: 'user_id,id' },
      )).error)
    }
    return text(`Profile updated. ${SYNC_NOTE}`)
  })

  server.registerTool('get_live_workout', {
    description: "Read the workout in progress on the phone, if any, with session_id, session_exercise_id and set_id values. The phone sends changes about every 15 seconds while the app is open. Call before changing a live workout.",
    inputSchema: z.object({}), annotations: { readOnlyHint: true },
  }, async () => {
    const { data, error } = await db.from('swoll_workout_sessions').select('id').is('ended_at', null).is('deleted_at', null).order('started_at', { ascending: false }).limit(1)
    fail(error)
    if (!data?.length) return text('No workout in progress, or the phone has not synced it yet.')
    return workoutDetail(db, data[0].id)
  })

  server.registerTool('swap_exercise', {
    description: "Swap an exercise in a workout for another. Sets already logged stay under the original, and the new exercise gets the remaining sets. weight is the new target in the user's units." + ' ' + CLIENT_RULE,
    inputSchema: z.object({ session_exercise_id: z.string(), exercise_id: z.string(), weight: z.number().min(0).optional() }),
  }, async (p) => {
    const e = await liveRow(db, 'swoll_session_exercises', p.session_exercise_id, 'workout exercise')
    const s = await liveRow(db, 'swoll_workout_sessions', e.session_id, 'workout')
    const replacement = (await assertExercises(db, [p.exercise_id])).get(p.exercise_id)
    const { data: done, error } = await db.from('swoll_set_logs').select('id').eq('session_exercise_id', e.id).eq('is_warmup', false).is('deleted_at', null)
    fail(error)
    // Matches the app: an unloaded variation uses its own rep range.
    const unloaded = ['BODYWEIGHT', 'BAND', 'TIMED'].includes(replacement.load_type)
    const range = unloaded ? { rep_low: replacement.rep_range_low, rep_high: replacement.rep_range_high } : { rep_low: e.rep_low, rep_high: e.rep_high }
    const target = p.weight === undefined ? null : toKg(p.weight, await units(db))
    const now = await clock(db)
    if (!done?.length) {
      // Warm-ups were planned for the old lift's weight, so they don't carry over.
      await updated(db.from('swoll_session_exercises').update({ exercise_id: replacement.id, ...range, target_weight_kg: target, warmup_sets: null, updated_at: now }).eq('id', e.id).select('id'), `workout exercise ${e.id}`)
    } else {
      const { data: later, error: e2 } = await db.from('swoll_session_exercises').select('id, position').eq('session_id', e.session_id).gt('position', e.position).is('deleted_at', null)
      fail(e2)
      for (const x of later ?? []) fail((await db.from('swoll_session_exercises').update({ position: x.position + 1, updated_at: now }).eq('id', x.id)).error)
      fail((await db.from('swoll_session_exercises').update({ target_sets: done.length, updated_at: now }).eq('id', e.id)).error)
      fail((await db.from('swoll_session_exercises').insert({
        id: crypto.randomUUID(), session_id: e.session_id, position: e.position + 1, slot_id: e.slot_id, exercise_id: replacement.id,
        target_sets: Math.max(1, e.target_sets - done.length), ...range, target_weight_kg: target, updated_at: now,
      })).error)
    }
    return text(`Swapped to ${replacement.name}. ${s.ended_at == null ? LIVE_NOTE : SYNC_NOTE}`)
  })

  server.registerTool('get_workout', {
    description: 'Read one workout with session_exercise_id and set_id values, in the user\'s units. Call before editing a past workout.',
    inputSchema: z.object({ session_id: z.string() }), annotations: { readOnlyHint: true },
  }, async ({ session_id }) => {
    return workoutDetail(db, session_id)
  })

  server.registerTool('edit_workout', {
    description: "Change a workout's name, notes or location, or a finished workout's date, start time or duration. Its sets move with it. Only include what changes.",
    inputSchema: z.object({
      session_id: z.string(), name: z.string().min(1).optional(), notes: z.string().optional(), location: z.enum(LOCATIONS).optional(),
      date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/).describe('YYYY-MM-DD; keeps the time of day').optional(),
      start_time: z.string().describe('ISO 8601 with offset, e.g. 2026-12-08T18:30:00-05:00; overrides date').optional(),
      duration_minutes: z.number().int().min(1).max(600).optional(),
    }),
  }, async (p) => {
    const s = await liveRow(db, 'swoll_workout_sessions', p.session_id, 'workout')
    if (s.ended_at == null) {
      if (p.date !== undefined || p.start_time !== undefined || p.duration_minutes !== undefined) throw new Error('Date, start time and duration can only change once the workout is finished.')
      const patch: Record<string, unknown> = { updated_at: await clock(db) }
      for (const k of ['name', 'notes', 'location'] as const) if (p[k] !== undefined) patch[k] = p[k]
      await updated(db.from('swoll_workout_sessions').update(patch).eq('id', s.id).select('id'), `workout ${s.id}`)
      return text(`Workout updated. ${LIVE_NOTE}`)
    }
    const oldMinutes = (s.ended_at - s.started_at) / 60000
    let start = s.started_at
    if (p.start_time !== undefined) {
      start = Date.parse(p.start_time)
      if (isNaN(start)) throw new Error('start_time must be ISO 8601, e.g. 2026-12-08T18:30:00-05:00')
    } else if (p.date !== undefined) {
      if (!realDate(p.date)) throw new Error('date must be a real YYYY-MM-DD date')
      start = s.started_at + (Date.parse(`${p.date}T00:00:00Z`) - Date.parse(`${day(s.started_at)}T00:00:00Z`))
    }
    const minutes = p.duration_minutes ?? oldMinutes
    const end = start + minutes * 60000
    if (end > Date.now() + 60000) throw new Error("A finished workout can't end in the future")
    const now = await clock(db)
    const patch: Record<string, unknown> = { updated_at: now, started_at: start, ended_at: end }
    for (const k of ['name', 'notes', 'location'] as const) if (p[k] !== undefined) patch[k] = p[k]
    // Calorie estimates are linear in duration, so scale the phone's estimate rather than recompute it here.
    const scale = minutes / oldMinutes
    if (s.active_kcal != null) patch.active_kcal = s.active_kcal * scale
    if (s.total_kcal != null) patch.total_kcal = s.total_kcal * scale
    await updated(db.from('swoll_workout_sessions').update(patch).eq('id', s.id).select('id'), `workout ${s.id}`)
    const { data: sets, error } = await db.from('swoll_set_logs').select('id, completed_at').eq('session_id', s.id).is('deleted_at', null)
    fail(error)
    for (const x of sets ?? []) {
      const t = Math.min(Math.max(x.completed_at - s.started_at + start, start), end)
      if (t !== x.completed_at) fail((await db.from('swoll_set_logs').update({ completed_at: t, updated_at: now }).eq('id', x.id)).error)
    }
    const timing = start !== s.started_at || end !== s.ended_at
    return text(`Workout updated. ${SYNC_NOTE}` + (timing && s.health_connect_record_id ? ' Its Health Connect entry keeps the old times; the user can fix it with Coach in the app.' : ''))
  })

  server.registerTool('delete_workout', {
    description: 'Delete a finished workout or class from history and progress. Confirm with the user first. Get session_id from list_workouts.',
    inputSchema: z.object({ session_id: z.string() }), annotations: { destructiveHint: true },
  }, async ({ session_id }) => {
    const s = await liveRow(db, 'swoll_workout_sessions', session_id, 'workout')
    if (s.ended_at == null) throw new Error('That workout is still in progress on the phone; abandon it there.')
    const now = await clock(db)
    const gone = { deleted_at: now, updated_at: now }
    fail((await db.from('swoll_set_logs').update(gone).eq('session_id', s.id).is('deleted_at', null)).error)
    fail((await db.from('swoll_session_exercises').update(gone).eq('session_id', s.id).is('deleted_at', null)).error)
    await updated(db.from('swoll_workout_sessions').update(gone).eq('id', s.id).select('id'), `workout ${s.id}`)
    return text(`Deleted "${s.name}" from ${day(s.started_at)}. ${SYNC_NOTE}` + (s.health_connect_record_id ? ' Its Health Connect entry stays; delete it there, or delete the workout with Coach in the app instead.' : ''))
  })

  server.registerTool('add_workout_exercise', {
    description: 'Add an exercise to the workout in progress or a finished one. Then log its sets with log_set.' + ' ' + CLIENT_RULE,
    inputSchema: z.object({
      session_id: z.string(), exercise_id: z.string(), sets: z.number().int().min(1).max(10),
      rep_low: z.number().int().min(1), rep_high: z.number().int().min(1).max(100),
      weight: z.number().min(0).describe("Target weight in the user's units").optional(),
      warmup_sets: warmupSetsSchema.optional(),
    }),
  }, async (p) => {
    if (p.rep_low > p.rep_high) throw new Error('rep_low is above rep_high')
    const s = await liveRow(db, 'swoll_workout_sessions', p.session_id, 'workout')
    const lib = await assertExercises(db, [p.exercise_id])
    const { data: entries, error } = await db.from('swoll_session_exercises').select('position').eq('session_id', s.id).is('deleted_at', null)
    fail(error)
    const id = crypto.randomUUID()
    fail((await db.from('swoll_session_exercises').insert({
      id, session_id: s.id, position: Math.max(-1, ...(entries ?? []).map((e: Db) => e.position)) + 1, exercise_id: p.exercise_id,
      target_sets: p.sets, rep_low: p.rep_low, rep_high: p.rep_high,
      target_weight_kg: p.weight === undefined ? null : toKg(p.weight, await units(db)),
      warmup_sets: p.warmup_sets === undefined ? null : toWarmupRows(p.warmup_sets, await units(db)), updated_at: await clock(db),
    })).error)
    return text(`Added ${lib.get(p.exercise_id).name} (session_exercise_id ${id}). ${SYNC_NOTE}`)
  })

  server.registerTool('edit_workout_exercise', {
    description: "Change an exercise in the workout in progress or a finished one: target sets, rep range, target weight, warm-up sets, or its place in the order. Only include what changes." + ' ' + CLIENT_RULE,
    inputSchema: z.object({
      session_exercise_id: z.string(), sets: z.number().int().min(0).max(10).optional(),
      rep_low: z.number().int().min(1).optional(), rep_high: z.number().int().min(1).max(100).optional(),
      weight: z.number().min(0).describe("Target weight in the user's units").optional(),
      warmup_sets: warmupSetsSchema.optional(),
      position: z.number().int().min(0).describe("0-based place in the workout's order; the others shift to make room").optional(),
    }),
  }, async (p) => {
    const e = await liveRow(db, 'swoll_session_exercises', p.session_exercise_id, 'workout exercise')
    if ((p.rep_low ?? e.rep_low) > (p.rep_high ?? e.rep_high)) throw new Error('rep_low is above rep_high')
    const patch: Record<string, unknown> = { updated_at: await clock(db) }
    if (p.sets !== undefined) patch.target_sets = p.sets
    if (p.rep_low !== undefined) patch.rep_low = p.rep_low
    if (p.rep_high !== undefined) patch.rep_high = p.rep_high
    if (p.weight !== undefined) patch.target_weight_kg = toKg(p.weight, await units(db))
    if (p.warmup_sets !== undefined) patch.warmup_sets = toWarmupRows(p.warmup_sets, await units(db))
    if (p.position !== undefined) {
      const { data: rows, error } = await db.from('swoll_session_exercises').select('id, position').eq('session_id', e.session_id).is('deleted_at', null).order('position')
      fail(error)
      const others = (rows ?? []).filter((x: Db) => x.id !== e.id)
      if (p.position > others.length) throw new Error(`position must be 0 to ${others.length}`)
      others.splice(p.position, 0, { id: e.id })
      patch.position = p.position
      for (const [i, x] of others.entries()) {
        if (x.id !== e.id && x.position !== i) fail((await db.from('swoll_session_exercises').update({ position: i, updated_at: patch.updated_at }).eq('id', x.id)).error)
      }
    }
    await updated(db.from('swoll_session_exercises').update(patch).eq('id', e.id).select('id'), `workout exercise ${e.id}`)
    return text(`Exercise updated. ${SYNC_NOTE}`)
  })

  server.registerTool('remove_workout_exercise', {
    description: 'Remove an exercise and all its logged sets from a workout. Confirm with the user first.',
    inputSchema: z.object({ session_exercise_id: z.string() }), annotations: { destructiveHint: true },
  }, async ({ session_exercise_id }) => {
    const e = await liveRow(db, 'swoll_session_exercises', session_exercise_id, 'workout exercise')
    const now = await clock(db)
    fail((await db.from('swoll_set_logs').update({ deleted_at: now, updated_at: now }).eq('session_exercise_id', e.id).is('deleted_at', null)).error)
    await updated(db.from('swoll_session_exercises').update({ deleted_at: now, updated_at: now }).eq('id', e.id).select('id'), `workout exercise ${e.id}`)
    return text(`Removed. ${SYNC_NOTE}`)
  })

  server.registerTool('log_set', {
    description: "Log a set in the workout in progress, or add a missed set to a finished one. Weight is in the user's units (0 for bodyweight). Get session_exercise_id from get_live_workout or get_workout.",
    inputSchema: z.object({
      session_exercise_id: z.string(), weight: z.number().min(0), reps: z.number().int().min(0).max(500),
      rpe: z.number().int().min(1).max(10).optional(), warmup: z.boolean().default(false),
    }),
  }, async (p) => {
    const e = await liveRow(db, 'swoll_session_exercises', p.session_exercise_id, 'workout exercise')
    const s = await liveRow(db, 'swoll_workout_sessions', e.session_id, 'workout')
    const { data: sets, error } = await db.from('swoll_set_logs').select('session_exercise_id, is_warmup, completed_at').eq('session_id', s.id).is('deleted_at', null)
    fail(error)
    // History, PRs and weekly volume key on completed_at, so the set goes inside the workout.
    const last = Math.max(s.started_at, ...(sets ?? []).map((x: Db) => x.completed_at))
    const now = Date.now()
    const stamp = await clock(db)
    fail((await db.from('swoll_set_logs').insert({
      id: crypto.randomUUID(), session_id: s.id, session_exercise_id: e.id, exercise_id: e.exercise_id,
      set_index: (sets ?? []).filter((x: Db) => x.session_exercise_id === e.id && x.is_warmup === p.warmup).length,
      weight_kg: toKg(p.weight, await units(db)), reps: p.reps, rpe: p.rpe ?? null, is_warmup: p.warmup,
      completed_at: s.ended_at == null ? now : Math.min(last + 60000, s.ended_at), updated_at: stamp,
    })).error)
    return text(`Set logged. ${s.ended_at == null ? LIVE_NOTE : SYNC_NOTE}`)
  })

  server.registerTool('edit_set', {
    description: "Correct a logged set. Weight is in the user's units. Get set_id from get_workout. Only include what changes.",
    inputSchema: z.object({
      set_id: z.string(), weight: z.number().min(0).max(2000).optional(), reps: z.number().int().min(0).max(500).optional(),
      rpe: z.number().int().min(1).max(10).nullable().describe('null clears it').optional(), warmup: z.boolean().optional(),
    }),
  }, async (p) => {
    const patch: Record<string, unknown> = { updated_at: await clock(db) }
    if (p.weight !== undefined) patch.weight_kg = toKg(p.weight, await units(db))
    if (p.reps !== undefined) patch.reps = p.reps
    if (p.rpe !== undefined) patch.rpe = p.rpe
    if (p.warmup !== undefined) patch.is_warmup = p.warmup
    await updated(db.from('swoll_set_logs').update(patch).eq('id', p.set_id).is('deleted_at', null).select('id'), `set ${p.set_id}`)
    return text(`Set updated. ${SYNC_NOTE}`)
  })

  server.registerTool('delete_set', {
    description: 'Delete one logged set. Get set_id from get_workout.',
    inputSchema: z.object({ set_id: z.string() }), annotations: { destructiveHint: true },
  }, async ({ set_id }) => {
    const now = await clock(db)
    await updated(db.from('swoll_set_logs').update({ deleted_at: now, updated_at: now }).eq('id', set_id).is('deleted_at', null).select('id'), `set ${set_id}`)
    return text(`Set deleted. ${SYNC_NOTE}`)
  })

  server.registerTool('log_activity', {
    description: 'Log a class or cardio session the user already did (yoga, cycling, pilates and so on). It counts toward their streak.',
    inputSchema: z.object({
      type: z.enum(ACTIVITIES), minutes: z.number().int().min(5).max(600),
      date: z.string().regex(/^\d{4}-\d{2}-\d{2}$/).describe('YYYY-MM-DD; defaults to today').optional(),
    }),
  }, async (p) => {
    const { data: prof } = await db.from('swoll_user_profile').select('current_location').eq('id', 'profile').maybeSingle()
    const now = Date.now()
    const stamp = await clock(db)
    if (p.date !== undefined && !realDate(p.date)) throw new Error('date must be a real YYYY-MM-DD date')
    const end = p.date ? Math.min(Date.parse(`${p.date}T12:00:00Z`) + p.minutes * 60000, now) : now
    const label = ACTIVITY_LABELS[p.type]
    const who = await client(db)
    const location = prof?.current_location ?? 'GYM'
    const kcal = estimateKcal(p.minutes, who.weightKg, location, who.age, who.heightCm, who.sex, p.type)
    fail((await db.from('swoll_workout_sessions').insert({
      id: crypto.randomUUID(), name: label, location, activity: p.type,
      started_at: end - p.minutes * 60000, ended_at: end, ...kcal, updated_at: stamp,
    })).error)
    return text(`Logged ${label}, ${p.minutes} min, about ${Math.round(kcal.total_kcal)} kcal. ${SYNC_NOTE} It isn't written to Health Connect; log classes in the app for that.`)
  })
}
