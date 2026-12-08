import http from './http'

export function listGroups() {
  return http.get('/api/short-link/admin/v1/group')
}

export function saveGroup(name) {
  return http.post('/api/short-link/admin/v1/group', { name })
}

export function updateGroup(gid, name) {
  return http.put('/api/short-link/admin/v1/group', { gid, name })
}

export function deleteGroup(gid) {
  return http.delete('/api/short-link/admin/v1/group', {
    params: { gid }
  })
}

export function sortGroups(items) {
  return http.post('/api/short-link/admin/v1/group/sort', items)
}
