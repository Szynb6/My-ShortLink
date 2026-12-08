export function formatDateTimeForApi(value) {
  if (!value) {
    return null
  }
  const normalized = value.trim().replace('T', ' ')
  if (/^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/.test(normalized)) {
    return `${normalized}:00`
  }
  return normalized
}

export function formatDateTimeForInput(value) {
  if (!value) {
    return ''
  }
  return value.trim().replace(' ', 'T').slice(0, 16)
}

export function utf8ByteLength(str) {
  if (!str) {
    return 0
  }
  return new TextEncoder().encode(str).length
}
