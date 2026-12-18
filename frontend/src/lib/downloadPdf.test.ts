import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { savePdfDownload } from './downloadPdf'

beforeEach(() => {
  vi.useFakeTimers()
  vi.stubGlobal('URL', class extends URL {
    static createObjectURL = vi.fn(() => 'blob:salary-pdf')
    static revokeObjectURL = vi.fn()
  })
})
afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks(); vi.unstubAllGlobals() })

it('clicks an attached download link and keeps its URL alive while Edge consumes it', () => {
  let clicked: HTMLAnchorElement | undefined
  vi.spyOn(HTMLAnchorElement.prototype, 'click').mockImplementation(function (this: HTMLAnchorElement) {
    expect(document.body.contains(this)).toBe(true)
    clicked = this
  })
  savePdfDownload(new Blob(['%PDF-1.7 test'], { type: 'application/pdf' }), 'salary-slip-2026-11.pdf')
  expect(clicked?.download).toBe('salary-slip-2026-11.pdf')
  expect(clicked?.isConnected).toBe(false)
  expect(URL.revokeObjectURL).not.toHaveBeenCalled()
  vi.advanceTimersByTime(60000)
  expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:salary-pdf')
})

it('rejects empty responses before creating a download', () => {
  expect(() => savePdfDownload(new Blob([]), 'salary.pdf')).toThrow('empty PDF')
  expect(URL.createObjectURL).not.toHaveBeenCalled()
})
