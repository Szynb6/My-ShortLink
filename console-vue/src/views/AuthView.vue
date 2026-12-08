<script setup>
import { computed, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Link2, LogIn, UserPlus } from 'lucide-vue-next'
import { hasUsername, login, register } from '@/api/user'
import { setAuth } from '@/utils/auth'
import { utf8ByteLength } from '@/utils/format'
import { toast } from '@/utils/toast'

const router = useRouter()
const activeTab = ref('login')
const submitting = ref(false)
const checkingUsername = ref(false)
const usernameStatus = ref(null) // null | 'available' | 'taken'

const loginForm = reactive({
  username: '',
  password: ''
})

const registerForm = reactive({
  username: '',
  password: '',
  realName: '',
  phone: '',
  mail: ''
})

const passwordBytes = computed(() => utf8ByteLength(registerForm.password))
const passwordTooLong = computed(() => passwordBytes.value > 72)

function switchTab(tab) {
  activeTab.value = tab
}

async function handleCheckUsername() {
  const username = registerForm.username.trim()
  if (!username) {
    usernameStatus.value = null
    return
  }
  checkingUsername.value = true
  try {
    const available = await hasUsername(username)
    usernameStatus.value = available ? 'available' : 'taken'
  } catch (err) {
    usernameStatus.value = null
    toast.error(err.message)
  } finally {
    checkingUsername.value = false
  }
}

async function handleLogin() {
  const username = loginForm.username.trim()
  if (!username || !loginForm.password) {
    toast.error('请输入用户名和密码')
    return
  }
  submitting.value = true
  try {
    const data = await login({ username, password: loginForm.password })
    setAuth(username, data.token)
    toast.success('登录成功')
    router.replace({ name: 'workspace' })
  } catch (err) {
    toast.error(err.message)
  } finally {
    submitting.value = false
  }
}

async function handleRegister() {
  const username = registerForm.username.trim()
  if (!username || !registerForm.password.trim()) {
    toast.error('用户名和密码不能为空')
    return
  }
  if (passwordTooLong.value) {
    toast.error('密码不能超过 72 个 UTF-8 字节')
    return
  }
  submitting.value = true
  try {
    await register({
      username,
      password: registerForm.password,
      realName: registerForm.realName.trim() || null,
      phone: registerForm.phone.trim() || null,
      mail: registerForm.mail.trim() || null
    })
    toast.success('注册成功，请登录')
    loginForm.username = username
    loginForm.password = ''
    registerForm.password = ''
    usernameStatus.value = null
    activeTab.value = 'login'
  } catch (err) {
    toast.error(err.message)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <main class="auth-page">
    <section class="auth-card panel">
      <header class="auth-header">
        <div class="brand-row">
          <span class="brand-mark">
            <Link2 :size="18" />
          </span>
          <h1 class="auth-title">MyShortLink 控制台</h1>
        </div>
        <p class="auth-subtitle">短链接前后端联调台 · 通过 Vite 代理连接网关</p>
      </header>

      <div class="auth-tabs" role="tablist">
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'login'"
          class="auth-tab"
          :class="{ active: activeTab === 'login' }"
          @click="switchTab('login')"
        >
          <LogIn :size="15" />
          登录
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="activeTab === 'register'"
          class="auth-tab"
          :class="{ active: activeTab === 'register' }"
          @click="switchTab('register')"
        >
          <UserPlus :size="15" />
          注册账号
        </button>
      </div>

      <form v-if="activeTab === 'login'" class="auth-form" @submit.prevent="handleLogin">
        <label class="field">
          <span class="field-label">用户名</span>
          <input
            v-model="loginForm.username"
            class="input"
            type="text"
            autocomplete="username"
            placeholder="请输入用户名"
            required
          />
        </label>

        <label class="field">
          <span class="field-label">密码</span>
          <input
            v-model="loginForm.password"
            class="input"
            type="password"
            autocomplete="current-password"
            placeholder="请输入密码"
            required
          />
        </label>

        <button type="submit" class="btn btn-primary submit-btn" :disabled="submitting">
          {{ submitting ? '登录中...' : '登录控制台' }}
        </button>
      </form>

      <form v-else class="auth-form" @submit.prevent="handleRegister">
        <div class="field">
          <div class="field-label">
            <span>用户名</span>
            <span v-if="usernameStatus === 'available'" class="status-ok">用户名可用</span>
            <span v-else-if="usernameStatus === 'taken'" class="status-bad">用户名已存在</span>
          </div>
          <div class="input-with-action">
            <input
              v-model="registerForm.username"
              class="input"
              type="text"
              autocomplete="username"
              placeholder="1~256 个字符"
              required
              @input="usernameStatus = null"
              @blur="handleCheckUsername"
            />
            <button
              type="button"
              class="btn btn-secondary"
              :disabled="checkingUsername || !registerForm.username.trim()"
              @click="handleCheckUsername"
            >
              {{ checkingUsername ? '检查中' : '检查' }}
            </button>
          </div>
        </div>

        <label class="field">
          <span class="field-label">
            <span>密码</span>
            <span class="field-hint tabular" :class="{ 'status-bad': passwordTooLong }">
              {{ passwordBytes }} / 72 字节
            </span>
          </span>
          <input
            v-model="registerForm.password"
            class="input"
            type="password"
            autocomplete="new-password"
            placeholder="非空且不超过 72 个 UTF-8 字节"
            required
          />
        </label>

        <div class="field-grid">
          <label class="field">
            <span class="field-label">真实姓名（可选）</span>
            <input v-model="registerForm.realName" class="input" type="text" placeholder="如：张三" />
          </label>
          <label class="field">
            <span class="field-label">手机号（可选）</span>
            <input v-model="registerForm.phone" class="input" type="tel" placeholder="11 位手机号" />
          </label>
        </div>

        <label class="field">
          <span class="field-label">邮箱（可选）</span>
          <input v-model="registerForm.mail" class="input" type="email" placeholder="name@example.com" />
        </label>

        <button type="submit" class="btn btn-primary submit-btn" :disabled="submitting || passwordTooLong">
          {{ submitting ? '注册中...' : '创建账号' }}
        </button>
      </form>

      <footer class="auth-footer">
        <span class="badge badge-neutral mono">/api -&gt; 127.0.0.1:8000</span>
        <span class="field-hint">网关白名单放行注册、登录与重名校验</span>
      </footer>
    </section>
  </main>
</template>

<style scoped>
.auth-page {
  min-height: 100vh;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px 16px;
}

.auth-card {
  width: min(440px, 100%);
  padding: 28px 26px 22px;
}

.auth-header {
  margin-bottom: 20px;
}

.brand-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  border-radius: var(--radius-md);
  background: var(--accent-soft);
  color: var(--accent);
}

.auth-title {
  margin: 0;
  font-size: 1.25rem;
  font-weight: 600;
  letter-spacing: -0.02em;
}

.auth-subtitle {
  margin: 8px 0 0;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.auth-tabs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  padding: 4px;
  background: var(--bg-subtle);
  border-radius: var(--radius-md);
  margin-bottom: 18px;
}

.auth-tab {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  height: 32px;
  border: none;
  border-radius: var(--radius-sm);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) var(--ease-out),
    color var(--duration-fast) var(--ease-out),
    box-shadow var(--duration-fast) var(--ease-out);
}

.auth-tab.active {
  background: var(--bg-surface);
  color: var(--text-primary);
  box-shadow: var(--shadow-sm);
}

.auth-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.input-with-action {
  display: flex;
  gap: 8px;
}

.input-with-action .input {
  flex: 1;
}

.field-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.status-ok {
  font-size: 0.75rem;
  color: var(--success-text);
  font-weight: 600;
}

.status-bad {
  font-size: 0.75rem;
  color: var(--danger-text);
  font-weight: 600;
}

.submit-btn {
  width: 100%;
  height: 38px;
  margin-top: 4px;
}

.auth-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid var(--border-subtle);
}

@media (max-width: 480px) {
  .field-grid {
    grid-template-columns: 1fr;
  }
}
</style>
