/** Keep the object URL alive until the browser has consumed the download. */
export function savePdfDownload(blob: Blob, filename: string): void {
  if (!(blob instanceof Blob) || blob.size === 0) throw new Error('The server returned an empty PDF. Please retry.')
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = filename
  document.body.appendChild(link)
  try {
    link.click()
  } catch (error) {
    URL.revokeObjectURL(url)
    throw error
  } finally {
    link.remove()
  }
  window.setTimeout(() => URL.revokeObjectURL(url), 60_000)
}

export async function pdfResponseError(data: unknown, fallback: string): Promise<string> {
  if (data instanceof Blob && /json|text/i.test(data.type)) {
    try {
      const body = JSON.parse(await data.text()) as { message?: unknown; detail?: unknown }
      if (typeof body.message === 'string') return body.message
      if (typeof body.detail === 'string') return body.detail
    } catch { /* Keep the user-facing fallback for HTML or malformed errors. */ }
  }
  return fallback
}
