import { useQuery } from '@tanstack/react-query'
import { apiClient } from '../api/client'
import type { TravelClassOption } from '../types/api'

export function useTravelClasses() {
  return useQuery({
    queryKey: ['master-travel-classes'],
    queryFn: async () => (await apiClient.get<TravelClassOption[]>('/v1/master/travel-classes')).data,
  })
}

export function canonicalCategory(value: string): string {
  return value === 'CONVENTIONAL' ? 'SLEEPER' : value
}

export function canonicalTravelClass(mode: string, category: string, value: string): string {
  const code = value.toUpperCase().replace(/[^A-Z0-9]/g, '')
  if (mode === 'RAIL' && canonicalCategory(category) === 'SLEEPER') {
    if (['SL', 'SLEEPER', 'SLEEPERSL'].includes(code)) return 'SL'
    if (['AC2', 'ACII', 'ACIITIER', 'AC2TIER', 'ACIITIER2AC'].includes(code)) return '2AC'
    if (['AC3', 'ACIII', 'ACIIITIER', 'AC3TIER', 'ACIIITIER3AC'].includes(code)) return '3AC'
    if (['AC1', 'ACFIRST', 'FIRSTAC', 'ACFIRSTCLASS', 'ACFIRSTCLASS1AC'].includes(code)) return '1AC'
  }
  if (mode === 'AIR') {
    if (code === 'ECONOMYCLASS') return 'ECONOMY'
    if (['PREMIUMECONOMY', 'PREMIUMECONOMYCLASS'].includes(code)) return 'PREMIUM_ECONOMY'
    if (code === 'BUSINESSCLASS') return 'BUSINESS'
    if (code === 'FIRSTCLASS') return 'FIRST'
  }
  return value.trim().toUpperCase()
}
