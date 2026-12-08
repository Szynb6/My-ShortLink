import http from './http'

export function hasUsername(username) {
  return http.get('/api/short-link/admin/v1/user/has-username', {
    params: { username }
  })
}

export function register(payload) {
  return http.post('/api/short-link/admin/v1/user', payload)
}

export function login(payload) {
  return http.post('/api/short-link/admin/v1/user/login', payload)
}

export function checkLogin(username, token) {
  return http.get('/api/short-link/admin/v1/user/check-login', {
    params: { username, token }
  })
}

export function logout(username, token) {
  return http.delete('/api/short-link/admin/v1/user/logout', {
    params: { username, token }
  })
}

export function getUser(username) {
  return http.get(`/api/short-link/admin/v1/user/${encodeURIComponent(username)}`)
}

export function getActualUser(username) {
  return http.get(`/api/short-link/admin/v1/actual/user/${encodeURIComponent(username)}`)
}

export function updateUser(payload) {
  return http.put('/api/short-link/admin/v1/user', payload)
}
