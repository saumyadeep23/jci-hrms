/**
 * Business-readable labels for Post Management screens. Users identify employees by employee code + name and
 * posts by title + business post code; numeric database ids never reach the screen.
 */

/** "2801 — SAUMYADEEP GHOSH" */
export function formatEmployee(code: string | null | undefined, name: string | null | undefined): string {
  if (code && name) return `${code} — ${name}`
  return code ?? name ?? '—'
}

interface PostIdentity {
  title: string
  businessPostCode?: string | null
  postNumber?: string | null
  postCode?: string | null
}

/** The most business-meaningful code we hold for a post: business code, else post number, else the internal post code. */
export function postCodeOf(post: Pick<PostIdentity, 'businessPostCode' | 'postNumber' | 'postCode'>): string | null {
  return post.businessPostCode || post.postNumber || post.postCode || null
}

/** Title-first short label: "Manager (IT) — HO-IT-E3-004" */
export function formatPostShort(post: PostIdentity): string {
  const code = postCodeOf(post)
  return code ? `${post.title} — ${code}` : post.title
}

/** Full selector label: "Manager (IT) — HO-IT-E3-004 — IT / E3 — VACANT" */
export function formatPostFull(
  post: PostIdentity & { departmentName?: string | null; designationTitle?: string | null; vacancyStatus?: string | null },
): string {
  const parts = [post.title, postCodeOf(post)]
  const org = [post.departmentName, post.designationTitle].filter(Boolean).join(' / ')
  if (org) parts.push(org)
  if (post.vacancyStatus) parts.push(post.vacancyStatus)
  return parts.filter(Boolean).join(' — ')
}
