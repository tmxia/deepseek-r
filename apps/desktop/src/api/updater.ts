// 更新检查：对齐 Kotlin UpdateChecker / UpdateInfo。
// 仅做 GitHub releases/latest 拉取与 semver 比较；下载/安装走 electron-updater，真机阶段接入。

const REPOSITORY = 'tmxia/deepseek-r'
const RELEASES_PAGE_URL = `https://github.com/${REPOSITORY}/releases`
const SEMVER_RE = /^v?(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})(?:-.+)?$/

export type UpdateResult =
  | { upToDate: true }
  | { upToDate: false; version: string; releaseUrl: string; downloadUrl: string | null }

export function semverCompare(candidate: string, current: string): number | null {
  const a = SEMVER_RE.exec(candidate.trim())
  const b = SEMVER_RE.exec(current.trim())
  if (!a || !b) return null
  for (let i = 1; i <= 3; i++) {
    const diff = Number(a[i]) - Number(b[i])
    if (diff !== 0) return diff
  }
  return 0
}

interface ReleaseAsset {
  name?: string
  state?: string
  browser_download_url?: string
}

interface ReleaseJson {
  draft?: boolean
  prerelease?: boolean
  tag_name?: string
  html_url?: string
  assets?: ReleaseAsset[]
}

export function parseReleaseJson(body: string, installedVersion: string): UpdateResult {
  const obj = JSON.parse(body) as ReleaseJson
  if (obj.draft || obj.prerelease) return { upToDate: true }
  const tag = (obj.tag_name ?? '').trim()
  const version = tag.replace(/^v/, '')
  const cmp = semverCompare(version, installedVersion)
  if (cmp == null) throw new Error(`Invalid release version: ${tag}`)
  if (cmp <= 0) return { upToDate: true }

  const htmlUrl = obj.html_url?.startsWith('https://') ? obj.html_url : RELEASES_PAGE_URL
  let downloadUrl: string | null = null
  for (const asset of obj.assets ?? []) {
    const name = asset.name ?? ''
    const state = asset.state ?? ''
    const url = asset.browser_download_url ?? ''
    if (
      /\.exe$/i.test(name) &&
      (state === '' || state === 'uploaded') &&
      url.startsWith(`https://github.com/${REPOSITORY}/releases/download/`)
    ) {
      downloadUrl = url
      break
    }
  }
  return { upToDate: false, version, releaseUrl: htmlUrl, downloadUrl }
}

export async function checkLatestRelease(installedVersion: string): Promise<UpdateResult> {
  let resp: Response
  try {
    resp = await fetch(`https://api.github.com/repos/${REPOSITORY}/releases/latest`, {
      headers: { Accept: 'application/vnd.github+json', 'User-Agent': 'deepseek-r-desktop' },
    })
  } catch (e) {
    throw new Error(e instanceof Error ? e.message : String(e))
  }
  if (resp.status === 404) return { upToDate: true }
  if (!resp.ok) throw new Error(`HTTP ${resp.status}`)
  return parseReleaseJson(await resp.text(), installedVersion)
}
