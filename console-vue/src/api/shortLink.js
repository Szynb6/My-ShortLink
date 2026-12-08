import http from './http'

export function createShortLink(payload) {
  return http.post('/api/short-link/admin/v1/create', payload)
}

export async function batchCreateShortLinks(payload) {
  const response = await http.post('/api/short-link/admin/v1/create/batch', payload, {
    responseType: 'blob'
  })
  const contentType = String(response.headers?.['content-type'] || '')
  if (contentType.includes('application/json')) {
    const text = await response.data.text()
    const parsed = JSON.parse(text)
    const err = new Error(parsed.message || `批量创建失败（错误码：${parsed.code}）`)
    err.code = parsed.code
    throw err
  }
  const blobUrl = URL.createObjectURL(response.data)
  const link = document.createElement('a')
  link.href = blobUrl
  link.download = 'short-links.xlsx'
  document.body.appendChild(link)
  link.click()
  link.remove()
  URL.revokeObjectURL(blobUrl)
}

export function pageShortLinks({ gid, current = 1, size = 10, orderTag }) {
  return http.get('/api/short-link/admin/v1/page', {
    params: {
      gid,
      current,
      size,
      ...(orderTag ? { orderTag } : {})
    }
  })
}

export function updateShortLink(payload) {
  return http.put('/api/short-link/admin/v1/update', payload)
}

export function saveRecycleBin(payload) {
  return http.post('/api/short-link/admin/v1/recycle-bin/save', payload)
}

export function pageRecycleBin({ current = 1, size = 10 }) {
  return http.get('/api/short-link/admin/v1/recycle-bin/page', {
    params: { current, size }
  })
}

export function recoverRecycleBin(payload) {
  return http.post('/api/short-link/admin/v1/recycle-bin/recover', payload)
}

export function removeRecycleBin(payload) {
  return http.post('/api/short-link/admin/v1/recycle-bin/remove', payload)
}
