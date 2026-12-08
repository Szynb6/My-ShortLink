const USERNAME_KEY = 'myshortlink_username'
const TOKEN_KEY = 'myshortlink_token'

export function getAuth() {
  return {
    username: localStorage.getItem(USERNAME_KEY) || '',
    token: localStorage.getItem(TOKEN_KEY) || ''
  }
}

export function setAuth(username, token) {
  localStorage.setItem(USERNAME_KEY, username)
  localStorage.setItem(TOKEN_KEY, token)
}

export function clearAuth() {
  localStorage.removeItem(USERNAME_KEY)
  localStorage.removeItem(TOKEN_KEY)
}

export function isAuthenticated() {
  const { username, token } = getAuth()
  return Boolean(username && token)
}
