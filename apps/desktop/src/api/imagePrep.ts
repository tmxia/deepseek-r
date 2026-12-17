// 图片预处理：对齐旧端 ImageSpec 的最长边缩放口径；Web 端用 Canvas 压缩。
const MAX_EDGE = 4096

export interface PreparedImage {
  blob: Blob
  mimeType: string
  width: number
  height: number
}

function isImageType(mime: string): boolean {
  return mime.startsWith('image/')
}

/** 压缩图片到最长边 ≤ MAX_EDGE；非图片原样返回。 */
export async function prepareImage(file: File): Promise<PreparedImage> {
  if (!isImageType(file.type)) {
    return { blob: file, mimeType: file.type, width: 0, height: 0 }
  }

  const bitmap = await createImageBitmap(file)
  const scale = Math.min(1, MAX_EDGE / Math.max(bitmap.width, bitmap.height))
  const width = Math.max(1, Math.round(bitmap.width * scale))
  const height = Math.max(1, Math.round(bitmap.height * scale))

  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')
  if (!ctx) return { blob: file, mimeType: file.type, width: bitmap.width, height: bitmap.height }
  ctx.drawImage(bitmap, 0, 0, width, height)
  bitmap.close()

  // 保留 PNG 以支持透明；其他统一 JPEG。
  const mimeType = file.type === 'image/png' ? 'image/png' : 'image/jpeg'
  const blob = await new Promise<Blob | null>((resolve) =>
    canvas.toBlob(resolve, mimeType, 0.85),
  )
  return { blob: blob ?? file, mimeType, width, height }
}
