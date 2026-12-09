// Port of StartingLoad in the app (domain/StartingLoad.kt); keep the two in step. Sources are cited there.
const LB_PER_KG = 2.2046226218

/** Strength Level Beginner one-rep max / body weight, [male, female], per library exercise. */
const BEGINNER_RATIO: Record<string, [number, number]> = {
  barbell_bench_press: [0.50, 0.30], barbell_back_squat: [0.75, 0.50], barbell_deadlift: [1.00, 0.75],
  barbell_overhead_press: [0.35, 0.20], barbell_row: [0.50, 0.30], lat_pulldown: [0.50, 0.35],
  dumbbell_bench_press: [0.20, 0.10], goblet_squat: [0.20, 0.15], dumbbell_shoulder_press: [0.15, 0.10],
  one_arm_dumbbell_row: [0.20, 0.15], dumbbell_romanian_deadlift: [0.20, 0.15], seated_cable_row: [0.50, 0.35],
  machine_row: [0.50, 0.25], machine_shoulder_press: [0.25, 0.10], hip_thrust: [0.50, 0.50],
  romanian_deadlift: [0.75, 0.50], leg_press: [1.25, 0.75],
}

const AGE_CURVE: [number, number][] = [
  [15, 91 / 107], [20, 104 / 107], [25, 1], [40, 1], [45, 101 / 107], [50, 95 / 107], [55, 87 / 107],
  [60, 80 / 107], [65, 72 / 107], [70, 65 / 107], [75, 58 / 107], [80, 52 / 107], [85, 47 / 107], [90, 42 / 107],
]

export function ageFactor(age: number | null): number {
  if (age == null) return 1
  if (age <= AGE_CURVE[0][0]) return AGE_CURVE[0][1]
  const last = AGE_CURVE[AGE_CURVE.length - 1]
  if (age >= last[0]) return last[1]
  const i = AGE_CURVE.findIndex(([a]) => a > age)
  const [a0, f0] = AGE_CURVE[i - 1], [a1, f1] = AGE_CURVE[i]
  return f0 + (f1 - f0) * (age - a0) / (a1 - a0)
}

const hypertension = (notes: string) => /hypertension|high blood pressure|\bhbp\b/i.test(notes)

/** Loading.increment and Loading.roundKg from the app, rounding down. Returns kg. */
function roundDownKg(kg: number, loadType: string, lb: boolean): number {
  const step: Record<string, [number, number]> = {
    BARBELL: [5, 2.5], DUMBBELL: [5, 2], TIMED: [5, 2], KETTLEBELL: [9, 4], MACHINE: [10, 5], CABLE: [5, 2.5],
  }
  const s = step[loadType]?.[lb ? 0 : 1] ?? 0
  if (s === 0) return 0
  const value = lb ? kg * LB_PER_KG : kg
  let r = Math.floor(value / s) * s
  if (loadType === 'BARBELL') r = Math.max(r, lb ? 45 : 20)
  return lb ? r / LB_PER_KG : r
}

function roundNearestKg(kg: number, loadType: string, lb: boolean): number {
  const step: Record<string, [number, number]> = {
    BARBELL: [5, 2.5], DUMBBELL: [5, 2], TIMED: [5, 2], KETTLEBELL: [9, 4], MACHINE: [10, 5], CABLE: [5, 2.5],
  }
  const s = step[loadType]?.[lb ? 0 : 1] ?? 0
  if (s === 0) return 0
  const value = lb ? kg * LB_PER_KG : kg
  let r = Math.round(value / s) * s
  if (loadType === 'BARBELL') r = Math.max(r, lb ? 45 : 20)
  return lb ? r / LB_PER_KG : r
}

export function startingLoad(
  ex: { id: string; load_type: string; start_weight_kg: number },
  sex: string | null, bodyWeightKg: number | null, age: number | null, notes: string, lb: boolean,
): { weightKg: number; basis: string } {
  if (['BODYWEIGHT', 'BAND'].includes(ex.load_type)) return { weightKg: 0, basis: 'no external load' }
  const library = { weightKg: roundNearestKg(ex.start_weight_kg, ex.load_type, lb), basis: "the library's default for this lift" }
  const ratio = BEGINNER_RATIO[ex.id]
  if (!ratio || sex == null || bodyWeightKg == null) return library
  const cautious = (age != null && age >= 65) || hypertension(notes)
  const share = cautious ? 0.40 : 0.50
  const kg = roundDownKg(ratio[sex === 'MALE' ? 0 : 1] * bodyWeightKg * ageFactor(age) * share, ex.load_type, lb)
  const why = [`${share * 100}% of a beginner's one-rep max for your sex and body weight`]
  if (age != null && ageFactor(age) < 0.999) why.push(`adjusted for age ${age}`)
  if (cautious) why.push(hypertension(notes) ? 'kept low for high blood pressure' : 'kept low for age 65+')
  return { weightKg: kg, basis: why.join(', ') }
}
