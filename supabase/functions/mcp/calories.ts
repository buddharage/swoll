// Port of CalorieEstimator in the app, so workouts and classes logged here get the same estimate.
// MET x resting rate x hours; the resting rate is Mifflin-St Jeor BMR / 24 when weight, height and age are known,
// otherwise 1 kcal per kg per hour.
export const ACTIVITY_MET: Record<string, number> = {
  YOGA: 2.5, CYCLING: 7.0, PILATES: 3.0, HIIT: 8.0, RUNNING: 9.0, WALKING: 3.5, SWIMMING: 6.0, DANCE: 6.5, BOXING: 7.5, OTHER: 4.0,
}
const DEFAULT_BODY_WEIGHT_KG = 75

export function bmr(kg: number | null, heightCm: number | null, age: number | null, sex: string | null): number | null {
  if (kg == null || heightCm == null || age == null) return null
  const s = sex === 'MALE' ? 5 : sex === 'FEMALE' ? -161 : -78
  return 10 * kg + 6.25 * heightCm - 5 * age + s
}

export function estimateKcal(
  minutes: number, kg: number | null, location: string,
  age: number | null = null, heightCm: number | null = null, sex: string | null = null, activity: string | null = null,
) {
  const met = activity ? ACTIVITY_MET[activity] : location === 'BODYWEIGHT' ? 3.8 : 3.5
  const hours = Math.max(0, minutes) / 60
  const b = bmr(kg, heightCm, age, sex)
  const restingPerHour = b != null ? b / 24 : kg ?? DEFAULT_BODY_WEIGHT_KG
  return { active_kcal: (met - 1) * restingPerHour * hours, total_kcal: met * restingPerHour * hours }
}
