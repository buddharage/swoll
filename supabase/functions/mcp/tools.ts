// Tool names and argument shapes match the in-app Coach tools where they overlap.
import type { McpServer } from 'npm:@modelcontextprotocol/server@^2.0.0'
import { z } from 'npm:zod@^4.3.6'

// deno-lint-ignore no-explicit-any
type Db = any

const LB_PER_KG = 2.2046226218
const LOCATIONS = ['GYM', 'HOME', 'BODYWEIGHT'] as const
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
  const { data, error } = await db.from('swoll_exercises').select('id, name, pattern, primary_muscles, secondary_muscles, equipment, joint_friendly, rep_range_low, rep_range_high')
  fail(error)
  return new Map<string, Db>((data ?? []).map((e: Db) => [e.id, e]))
}

async function assertExercises(db: Db, ids: string[]) {
  const lib = await library(db)
  const unknown = [...new Set(ids)].filter((id) => !lib.has(id))
  if (unknown.length) throw new Error(`Unknown exercise_id: ${unknown.join(', ')}. Use search_exercises.`)
  return lib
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
    description: "Read the user's Swoll profile: goals, schedule, injuries, units, body weight and equipment per location.",
    inputSchema: z.object({}), annotations: { readOnlyHint: true },
  }, async () => {
    const [{ data: p, error }, { data: eq }] = await Promise.all([
      db.from('swoll_user_profile').select('*').eq('id', 'profile').maybeSingle(),
      db.from('swoll_location_equipment').select('location, equipment').is('deleted_at', null),
    ])
    fail(error)
    if (!p) return text('No profile yet. The user needs to sync from the Swoll app.')
    return text({
      name: p.name, goals: p.goals, days_per_week: p.days_per_week, session_minutes: p.session_minutes,
      injuries: p.injuries, units: p.units.toLowerCase(), current_location: p.current_location,
      body_weight: p.body_weight_kg == null ? null : toUser(p.body_weight_kg, p.units), equipment: eq,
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
      name: prog.name, weeks: prog.weeks, description: prog.description,
      days: (days ?? []).map((d: Db) => ({
        day_id: d.id, name: d.name, focus: d.focus,
        slots: (slots ?? []).filter((s: Db) => s.day_id === d.id).map((s: Db) => ({
          slot_id: s.id, exercise_id: s.exercise_id, name: lib.get(s.exercise_id)?.name ?? s.exercise_id,
          sets: s.sets, rep_low: s.rep_low, rep_high: s.rep_high,
        })),
      })),
    })
  })

  server.registerTool('list_workouts', {
    description: 'List finished workouts, newest first, with sets per exercise.',
    inputSchema: z.object({ limit: z.number().int().min(1).max(50).default(10) }), annotations: { readOnlyHint: true },
  }, async ({ limit }) => {
    const u = await units(db)
    const { data: sessions, error } = await db.from('swoll_workout_sessions').select('*').not('ended_at', 'is', null).is('deleted_at', null).order('started_at', { ascending: false }).limit(limit)
    fail(error)
    const ids = (sessions ?? []).map((s: Db) => s.id)
    const { data: sets } = await db.from('swoll_set_logs').select('*').in('session_id', ids).is('deleted_at', null).order('completed_at')
    const lib = await library(db)
    return text((sessions ?? []).map((s: Db) => ({
      date: new Date(s.started_at).toISOString().slice(0, 10), name: s.name, location: s.location,
      minutes: Math.round((s.ended_at - s.started_at) / 60000),
      exercises: Object.entries(
        (sets ?? []).filter((x: Db) => x.session_id === s.id && !x.is_warmup)
          .reduce((acc: Record<string, string[]>, x: Db) => {
            const name = lib.get(x.exercise_id)?.name ?? x.exercise_id
            ;(acc[name] ??= []).push(`${toUser(x.weight_kg, u)} x ${x.reps}${x.rpe ? ` @RPE${x.rpe}` : ''}`)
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
    description: 'Read daily recovery summaries synced from Health Connect (sleep, resting HR, HRV, steps, weight).',
    inputSchema: z.object({ days: z.number().int().min(1).max(90).default(14) }), annotations: { readOnlyHint: true },
  }, async ({ days }) => {
    const { data, error } = await db.from('swoll_daily_recovery').select('id, sleep_minutes, resting_heart_rate, hrv_rmssd_ms, steps, weight_kg').is('deleted_at', null).order('epoch_day', { ascending: false }).limit(days)
    fail(error)
    return text((data ?? []).map((r: Db) => ({ date: r.id, ...r, id: undefined })))
  })

  server.registerTool('search_exercises', {
    description: 'Search the Swoll exercise library. Only ids returned here are valid in other tools.',
    inputSchema: z.object({
      query: z.string().optional(), pattern: z.enum(PATTERNS).optional(), joint_friendly_only: z.boolean().default(false),
    }), annotations: { readOnlyHint: true },
  }, async ({ query, pattern, joint_friendly_only }) => {
    const lib = await library(db)
    const q = query?.toLowerCase()
    return text([...lib.values()]
      .filter((e) => !q || e.name.toLowerCase().includes(q) || e.primary_muscles.some((m: string) => m.toLowerCase().includes(q)))
      .filter((e) => !pattern || e.pattern === pattern)
      .filter((e) => !joint_friendly_only || e.joint_friendly)
      .slice(0, 40)
      .map((e) => ({ exercise_id: e.id, name: e.name, pattern: e.pattern, equipment: e.equipment, joint_friendly: e.joint_friendly, default_reps: `${e.rep_range_low}-${e.rep_range_high}` })))
  })

  server.registerTool('save_program', {
    description: 'Replace the active Swoll program. Confirm with the user before calling. Use exercise_id values from search_exercises; use gym exercises and the app swaps them for home automatically. The phone picks it up on its next sync.',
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
    const now = Date.now()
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
    return text(`Saved and activated "${p.name}". It reaches the phone on the next sync.`)
  })

  server.registerTool('edit_program_slot', {
    description: 'Change one slot of the active program (exercise, sets or rep range). Get slot_id from get_program.',
    inputSchema: z.object({
      slot_id: z.string(), exercise_id: z.string().optional(), sets: z.number().int().min(1).max(10).optional(),
      rep_low: z.number().int().min(1).optional(), rep_high: z.number().int().min(1).optional(),
    }),
  }, async ({ slot_id, exercise_id, sets, rep_low, rep_high }) => {
    const { data: slot, error } = await db.from('swoll_program_slots').select('*').eq('id', slot_id).maybeSingle()
    fail(error)
    if (!slot) throw new Error(`No slot ${slot_id}`)
    const patch: Record<string, unknown> = { updated_at: Date.now() }
    if (exercise_id) { const lib = await assertExercises(db, [exercise_id]); patch.exercise_id = exercise_id; patch.pattern = lib.get(exercise_id).pattern }
    if (sets) patch.sets = sets
    if (rep_low) patch.rep_low = rep_low
    if (rep_high) patch.rep_high = rep_high
    if ((rep_low ?? slot.rep_low) > (rep_high ?? slot.rep_high)) throw new Error('rep_low is above rep_high')
    fail((await db.from('swoll_program_slots').update(patch).eq('id', slot_id)).error)
    return text('Slot updated. It reaches the phone on the next sync.')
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
    const start = w.date ? new Date(`${w.date}T12:00:00Z`).getTime() : now - w.duration_minutes * 60000
    const sessionId = crypto.randomUUID()
    fail((await db.from('swoll_workout_sessions').insert({ id: sessionId, name: w.name, location: w.location, started_at: start, ended_at: start + w.duration_minutes * 60000, updated_at: now })).error)
    let total = 0
    for (const [pos, e] of w.exercises.entries()) {
      const seId = crypto.randomUUID()
      const reps = e.sets.map((s) => s.reps)
      fail((await db.from('swoll_session_exercises').insert({ id: seId, session_id: sessionId, position: pos, exercise_id: e.exercise_id, target_sets: e.sets.length, rep_low: Math.min(...reps), rep_high: Math.max(...reps), updated_at: now })).error)
      fail((await db.from('swoll_set_logs').insert(e.sets.map((s, i) => ({
        id: crypto.randomUUID(), session_id: sessionId, session_exercise_id: seId, exercise_id: e.exercise_id, set_index: i,
        weight_kg: toKg(s.weight, u), reps: s.reps, rpe: s.rpe ?? null, completed_at: start + i * 60000, updated_at: now,
      })))).error)
      total += e.sets.length
    }
    return text(`Logged ${total} sets across ${w.exercises.length} exercises. They reach the phone on the next sync.`)
  })

  server.registerTool('update_profile', {
    description: "Update the user's goals, schedule, injuries or units. Only include fields that change.",
    inputSchema: z.object({
      goals: z.string().optional(), days_per_week: z.number().int().min(1).max(7).optional(),
      session_minutes: z.number().int().min(10).max(180).optional(), injuries: z.string().optional(),
      units: z.enum(['lb', 'kg']).optional(),
    }),
  }, async (p) => {
    const patch: Record<string, unknown> = { updated_at: Date.now() }
    for (const k of ['goals', 'days_per_week', 'session_minutes', 'injuries'] as const) if (p[k] !== undefined) patch[k] = p[k]
    if (p.units) patch.units = p.units.toUpperCase()
    const { data, error } = await db.from('swoll_user_profile').update(patch).eq('id', 'profile').select('id')
    fail(error)
    if (!data?.length) throw new Error('No profile yet. Sync from the Swoll app first.')
    return text('Profile updated. It reaches the phone on the next sync.')
  })
}
