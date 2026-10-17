import { useCallback, useState } from 'react'

export interface GeoPosition {
  latitude: number
  longitude: number
  accuracy: number
}

export type LocationCaptureState =
  | 'IDLE'
  | 'REQUESTING_LOCATION'
  | 'LOCATION_ACQUIRED'
  | 'LOCATION_DENIED'
  | 'LOCATION_UNAVAILABLE'
  | 'LOCATION_TIMEOUT'
  | 'LOCATION_INACCURATE'

const GEOLOCATION_UNSUPPORTED =
  'Location services are not available in this browser. Please use a supported browser/device with location access enabled.'
const INSECURE_CONTEXT = 'Attendance location cannot be captured because this page is not running in a secure browser context.'
// Temporary technical ceiling while HR confirms a permanent attendance-accuracy policy.
// It blocks the known coarse-provider 1,000,000m result without changing its value.
const TECHNICAL_MAXIMUM_ACCURACY_METERS = 100_000

function errorFor(code: number): { state: LocationCaptureState; message: string } {
  switch (code) {
    case GeolocationPositionError.PERMISSION_DENIED:
      return {
        state: 'LOCATION_DENIED',
        message: 'Location permission is required to record attendance. Please allow location access for JCI HRMS and try again.',
      }
    case GeolocationPositionError.POSITION_UNAVAILABLE:
      return {
        state: 'LOCATION_UNAVAILABLE',
        message: 'Your current location could not be determined. Please ensure device location services are enabled and try again.',
      }
    case GeolocationPositionError.TIMEOUT:
      return { state: 'LOCATION_TIMEOUT', message: 'Location capture timed out. Please try again.' }
    default:
      return { state: 'LOCATION_UNAVAILABLE', message: 'Your current location could not be determined. Please try again.' }
  }
}

/** Captures only a browser-provided position. It deliberately has no coordinate or accuracy fallback. */
export function useGeolocation() {
  const [position, setPosition] = useState<GeoPosition | null>(null)
  const [state, setState] = useState<LocationCaptureState>('IDLE')
  const [error, setError] = useState<string | null>(null)

  const capture = useCallback(() => {
    // A previously captured location must not be reused after a new capture fails.
    setPosition(null)
    setError(null)

    if (!window.isSecureContext) {
      setState('LOCATION_UNAVAILABLE')
      setError(INSECURE_CONTEXT)
      return
    }
    if (!('geolocation' in navigator)) {
      setState('LOCATION_UNAVAILABLE')
      setError(GEOLOCATION_UNSUPPORTED)
      return
    }

    setState('REQUESTING_LOCATION')
    navigator.geolocation.getCurrentPosition(
      (capturedPosition) => {
        const { latitude, longitude, accuracy } = capturedPosition.coords
        if (
          !Number.isFinite(latitude) ||
          !Number.isFinite(longitude) ||
          !Number.isFinite(accuracy) ||
          latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180 || accuracy < 0
        ) {
          setState('LOCATION_UNAVAILABLE')
          setError('Your current location could not be determined. Please ensure device location services are enabled and try again.')
          return
        }
        if (accuracy > TECHNICAL_MAXIMUM_ACCURACY_METERS) {
          setState('LOCATION_INACCURATE')
          setError('Location detected, but accuracy is insufficient for attendance. Please enable precise location services or use a supported location-capable device.')
          return
        }
        setPosition({ latitude, longitude, accuracy })
        setState('LOCATION_ACQUIRED')
      },
      (geolocationError) => {
        const failure = errorFor(geolocationError.code)
        // Safe diagnostic: classification only, never coordinates or browser-provided error detail.
        // eslint-disable-next-line no-console
        console.info('Attendance location capture failed:', failure.state)
        setState(failure.state)
        setError(failure.message)
      },
      { enableHighAccuracy: true, timeout: 10_000, maximumAge: 0 },
    )
  }, [])

  return { position, state, error, loading: state === 'REQUESTING_LOCATION', capture }
}
