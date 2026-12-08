<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { Eye, EyeOff, LogOut, ShieldCheck } from 'lucide-vue-next'
import { checkLogin, getActualUser, getUser, logout, updateUser } from '@/api/user'
import { clearAuth, getAuth } from '@/utils/auth'
import { utf8ByteLength } from '@/utils/format'
import { toast } from '@/utils/toast'

const emit = defineEmits(['logged-out'])

const loading = ref(false)
const saving = ref(false)
const checkingSession = ref(false)
const showActualPhone = ref(false)
const maskedProfile = ref(null)
const actualProfile = ref(null)

const form = reactive({
  username: '',
  realName: '',
  phone: '',
  mail: '',
  password: ''
})

const passwordBytes = computed(() => utf8ByteLength(form.password))
const passwordTooLong = computed(() => passwordBytes.value > 72)

const displayedPhone = computed(() => {
  if (showActualPhone.value && actualProfile.value) {
    return actualProfile.value.phone || '未填写'
  }
  return maskedProfile.value?.phone || '未填写'
})

onMounted(loadProfile)

async function loadProfile() {
  const { username } = getAuth()
  if (!username) return
  loading.value = true
  try {
    const data = await getUser(username)
    maskedProfile.value = data
    form.username = data.username
    form.realName = data.realName || ''
    form.mail = data.mail || ''
    if (showActualPhone.value) {
      const actual = await getActualUser(username)
      actualProfile.value = actual
      form.phone = actual.phone || ''
    } else {
      form.phone = ''
    }
  } catch (err) {
    toast.error(err.message)
  } finally {
    loading.value = false
  }
}

async function toggleActualPhone() {
  const { username } = getAuth()
  if (!username) return
  if (showActualPhone.value) {
    showActualPhone.value = false
    return
  }
  try {
    const actual = await getActualUser(username)
    actualProfile.value = actual
    if (!form.phone) {
      form.phone = actual.phone || ''
    }
    showActualPhone.value = true
  } catch (err) {
    toast.error(err.message)
  }
}

async function handleSave() {
  if (passwordTooLong.value) {
    toast.error('新密码不能超过 72 个 UTF-8 字节')
    return
  }
  saving.value = true
  try {
    const phoneToSave = form.phone.trim() || actualProfile.value?.phone || null
    await updateUser({
      username: form.username,
      realName: form.realName.trim() || null,
      phone: phoneToSave,
      mail: form.mail.trim() || null,
      password: form.password.trim() ? form.password : null
    })
    form.password = ''
    toast.success('账号资料已更新')
    await loadProfile()
  } catch (err) {
    toast.error(err.message)
  } finally {
    saving.value = false
  }
}

async function handleCheckLogin() {
  const { username, token } = getAuth()
  checkingSession.value = true
  try {
    const valid = await checkLogin(username, token)
    if (valid) {
      toast.success('当前 Token 会话有效（Redis 校验通过）')
    } else {
      toast.error('当前 Token 在 Redis 中已失效')
    }
  } catch (err) {
    toast.error(err.message)
  } finally {
    checkingSession.value = false
  }
}

async function handleLogout() {
  const { username, token } = getAuth()
  try {
    await logout(username, token)
  } catch {
    // 即使后端已过期也清理本地态
  } finally {
    clearAuth()
    toast.info('已退出登录')
    emit('logged-out')
  }
}
</script>

<template>
  <section class="account-shell">
    <header class="toolbar">
      <div class="toolbar-title-group">
        <h1 class="toolbar-title">账号设置</h1>
        <span class="field-hint">用户信息查询（脱敏/无脱敏）、资料更新与 Redis 会话状态检查</span>
      </div>
    </header>

    <div class="account-grid">
      <div class="panel card-block">
        <h2 class="card-title">当前账号概览</h2>
        <div v-if="loading" class="skeleton-list">
          <div class="skeleton" style="width: 55%"></div>
          <div class="skeleton" style="width: 75%"></div>
          <div class="skeleton" style="width: 65%"></div>
        </div>
        <dl v-else class="info-list">
          <div class="info-row">
            <dt>用户 ID</dt>
            <dd class="mono tabular">{{ maskedProfile?.id ?? '-' }}</dd>
          </div>
          <div class="info-row">
            <dt>用户名</dt>
            <dd class="mono">{{ maskedProfile?.username ?? '-' }}</dd>
          </div>
          <div class="info-row">
            <dt>真实姓名</dt>
            <dd>{{ maskedProfile?.realName || '未填写' }}</dd>
          </div>
          <div class="info-row">
            <dt>手机号</dt>
            <dd class="phone-cell">
              <span class="mono tabular">{{ displayedPhone }}</span>
              <button
                type="button"
                class="btn btn-ghost btn-sm"
                @click="toggleActualPhone"
              >
                <EyeOff v-if="showActualPhone" :size="13" />
                <Eye v-else :size="13" />
                {{ showActualPhone ? '恢复脱敏' : '查看明文' }}
              </button>
            </dd>
          </div>
          <div class="info-row">
            <dt>邮箱</dt>
            <dd>{{ maskedProfile?.mail || '未填写' }}</dd>
          </div>
        </dl>

        <div class="session-actions">
          <button
            type="button"
            class="btn btn-secondary"
            :disabled="checkingSession"
            @click="handleCheckLogin"
          >
            <ShieldCheck :size="15" />
            {{ checkingSession ? '校验中...' : '校验登录状态' }}
          </button>
          <button type="button" class="btn btn-danger-ghost" @click="handleLogout">
            <LogOut :size="15" />
            退出登录
          </button>
        </div>
      </div>

      <div class="panel card-block">
        <h2 class="card-title">修改个人资料</h2>
        <form class="edit-form" @submit.prevent="handleSave">
          <label class="field">
            <span class="field-label">真实姓名</span>
            <input v-model="form.realName" class="input" type="text" placeholder="请输入真实姓名" />
          </label>

          <label class="field">
            <span class="field-label">
              <span>手机号</span>
              <span class="field-hint">留空则保留原手机号</span>
            </span>
            <input v-model="form.phone" class="input" type="tel" placeholder="输入新手机号" />
          </label>

          <label class="field">
            <span class="field-label">邮箱</span>
            <input v-model="form.mail" class="input" type="email" placeholder="name@example.com" />
          </label>

          <label class="field">
            <span class="field-label">
              <span>新密码（留空则不修改）</span>
              <span v-if="form.password" class="field-hint tabular" :class="{ 'status-bad': passwordTooLong }">
                {{ passwordBytes }} / 72 字节
              </span>
            </span>
            <input v-model="form.password" class="input" type="password" placeholder="输入新密码（BCrypt 加密存储）" />
          </label>

          <div class="form-footer">
            <button type="submit" class="btn btn-primary" :disabled="saving || passwordTooLong">
              {{ saving ? '保存中...' : '保存修改' }}
            </button>
          </div>
        </form>
      </div>
    </div>
  </section>
</template>

<style scoped>
.account-shell {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.toolbar-title-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.toolbar-title {
  margin: 0;
  font-size: 1.25rem;
  font-weight: 600;
  letter-spacing: -0.02em;
}

.account-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
  align-items: start;
}

.card-block {
  padding: 20px;
}

.card-title {
  margin: 0 0 16px;
  font-size: 0.9375rem;
  font-weight: 600;
}

.info-list {
  margin: 0;
  display: flex;
  flex-direction: column;
}

.info-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 0;
  border-bottom: 1px solid var(--border-subtle);
}

.info-row:last-child {
  border-bottom: none;
}

.info-row dt {
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.info-row dd {
  margin: 0;
  font-size: 0.875rem;
  font-weight: 500;
}

.phone-cell {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.session-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px solid var(--border-subtle);
}

.edit-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.form-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 4px;
}

.status-bad {
  color: var(--danger-text);
  font-weight: 600;
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

@media (max-width: 820px) {
  .account-grid {
    grid-template-columns: 1fr;
  }
}
</style>
