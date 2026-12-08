<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import {
  ArrowDown,
  ArrowUp,
  Folder,
  Link2,
  LogOut,
  Menu,
  Pencil,
  Plus,
  Trash2,
  UserCog,
  X
} from 'lucide-vue-next'
import AppDialog from '@/components/AppDialog.vue'
import AccountPanel from '@/components/AccountPanel.vue'
import RecycleBinPanel from '@/components/RecycleBinPanel.vue'
import ShortLinkPanel from '@/components/ShortLinkPanel.vue'
import { deleteGroup, listGroups, saveGroup, sortGroups, updateGroup } from '@/api/group'
import { logout } from '@/api/user'
import { clearAuth, getAuth } from '@/utils/auth'
import { toast } from '@/utils/toast'

const router = useRouter()
const auth = computed(() => getAuth())

const loadingGroups = ref(false)
const groups = ref([])
const activeSection = ref('links') // 'links' | 'recycle' | 'account'
const activeGid = ref('')
const mobileNavOpen = ref(false)

// Group create/rename dialog
const groupDialogOpen = ref(false)
const groupDialogMode = ref('create') // 'create' | 'rename'
const groupNameInput = ref('')
const editingGid = ref('')
const savingGroup = ref(false)

// Group delete dialog
const deleteDialogOpen = ref(false)
const pendingDeleteGroup = ref(null)
const deletingGroup = ref(false)

const activeGroup = computed(() => groups.value.find((g) => g.gid === activeGid.value) || null)

onMounted(loadGroups)

async function loadGroups() {
  loadingGroups.value = true
  try {
    const list = await listGroups()
    groups.value = Array.isArray(list) ? list : []
    if (groups.value.length > 0 && !groups.value.some((g) => g.gid === activeGid.value)) {
      activeGid.value = groups.value[0].gid
    } else if (groups.value.length === 0) {
      activeGid.value = ''
    }
  } catch (err) {
    toast.error(err.message)
  } finally {
    loadingGroups.value = false
  }
}

function selectGroup(gid) {
  activeGid.value = gid
  activeSection.value = 'links'
  mobileNavOpen.value = false
}

function selectSection(section) {
  activeSection.value = section
  mobileNavOpen.value = false
}

function openCreateGroup() {
  groupDialogMode.value = 'create'
  groupNameInput.value = ''
  editingGid.value = ''
  groupDialogOpen.value = true
}

function openRenameGroup(group) {
  groupDialogMode.value = 'rename'
  groupNameInput.value = group.name
  editingGid.value = group.gid
  groupDialogOpen.value = true
}

async function submitGroupDialog() {
  const name = groupNameInput.value.trim()
  if (!name) {
    toast.error('分组名称不能为空')
    return
  }
  savingGroup.value = true
  try {
    if (groupDialogMode.value === 'create') {
      await saveGroup(name)
      toast.success('分组创建成功')
    } else {
      await updateGroup(editingGid.value, name)
      toast.success('分组名称已更新')
    }
    groupDialogOpen.value = false
    await loadGroups()
  } catch (err) {
    toast.error(err.message)
  } finally {
    savingGroup.value = false
  }
}

function askDeleteGroup(group) {
  pendingDeleteGroup.value = group
  deleteDialogOpen.value = true
}

async function confirmDeleteGroup() {
  if (!pendingDeleteGroup.value) return
  deletingGroup.value = true
  try {
    await deleteGroup(pendingDeleteGroup.value.gid)
    deleteDialogOpen.value = false
    pendingDeleteGroup.value = null
    toast.success('分组已删除')
    await loadGroups()
  } catch (err) {
    toast.error(err.message)
  } finally {
    deletingGroup.value = false
  }
}

async function moveGroup(index, delta) {
  const targetIndex = index + delta
  if (targetIndex < 0 || targetIndex >= groups.value.length) return
  const reordered = [...groups.value]
  const [moved] = reordered.splice(index, 1)
  reordered.splice(targetIndex, 0, moved)

  const totalCount = reordered.length
  const payload = reordered.map((group, idx) => ({
    gid: group.gid,
    sortOrder: totalCount - idx
  }))
  try {
    await sortGroups(payload)
    toast.success('分组排序已保存')
    await loadGroups()
  } catch (err) {
    toast.error(err.message)
  }
}

async function handleQuickLogout() {
  const { username, token } = getAuth()
  try {
    await logout(username, token)
  } catch {
    // ignore expired session
  } finally {
    clearAuth()
    router.replace({ name: 'login' })
  }
}

function handleLoggedOut() {
  router.replace({ name: 'login' })
}
</script>

<template>
  <div class="workspace-layout">
    <header class="mobile-header">
      <button type="button" class="btn btn-ghost btn-icon" aria-label="打开菜单" @click="mobileNavOpen = true">
        <Menu :size="18" />
      </button>
      <div class="brand-compact">
        <Link2 :size="16" style="color: var(--accent)" />
        <span>MyShortLink</span>
      </div>
      <span class="mono field-hint">{{ auth.username }}</span>
    </header>

    <div v-if="mobileNavOpen" class="mobile-backdrop" @click="mobileNavOpen = false"></div>

    <aside class="sidebar" :class="{ open: mobileNavOpen }">
      <div class="sidebar-top">
        <div class="brand-compact">
          <span class="brand-mark">
            <Link2 :size="16" />
          </span>
          <span class="brand-name">MyShortLink</span>
        </div>
        <button
          type="button"
          class="btn btn-ghost btn-icon mobile-close"
          aria-label="关闭菜单"
          @click="mobileNavOpen = false"
        >
          <X :size="16" />
        </button>
      </div>

      <div class="sidebar-section">
        <div class="section-header">
          <span class="section-title">短链分组</span>
          <button type="button" class="btn btn-ghost btn-sm" @click="openCreateGroup">
            <Plus :size="14" />
            新建
          </button>
        </div>

        <div v-if="loadingGroups && groups.length === 0" class="group-skeletons">
          <div class="skeleton" style="height: 32px"></div>
          <div class="skeleton" style="height: 32px"></div>
          <div class="skeleton" style="height: 32px"></div>
        </div>

        <div v-else-if="groups.length === 0" class="group-empty">
          暂无分组，点击上方“新建”添加
        </div>

        <ul v-else class="group-list">
          <li
            v-for="(group, index) in groups"
            :key="group.gid"
            class="group-item"
            :class="{ active: activeSection === 'links' && activeGid === group.gid }"
          >
            <button type="button" class="group-main-btn" @click="selectGroup(group.gid)">
              <Folder :size="15" class="group-icon" />
              <span class="group-name" :title="group.name">{{ group.name }}</span>
              <span class="group-count tabular">{{ group.shortLinkCount }}</span>
            </button>
            <div class="group-item-actions">
              <button
                type="button"
                class="btn btn-ghost btn-icon"
                title="上移"
                aria-label="上移分组"
                :disabled="index === 0"
                @click.stop="moveGroup(index, -1)"
              >
                <ArrowUp :size="12" />
              </button>
              <button
                type="button"
                class="btn btn-ghost btn-icon"
                title="下移"
                aria-label="下移分组"
                :disabled="index === groups.length - 1"
                @click.stop="moveGroup(index, 1)"
              >
                <ArrowDown :size="12" />
              </button>
              <button
                type="button"
                class="btn btn-ghost btn-icon"
                title="重命名"
                aria-label="重命名分组"
                @click.stop="openRenameGroup(group)"
              >
                <Pencil :size="12" />
              </button>
              <button
                type="button"
                class="btn btn-danger-ghost btn-icon"
                title="删除"
                aria-label="删除分组"
                @click.stop="askDeleteGroup(group)"
              >
                <Trash2 :size="12" />
              </button>
            </div>
          </li>
        </ul>
      </div>

      <div class="sidebar-divider"></div>

      <nav class="sidebar-nav" aria-label="系统功能">
        <button
          type="button"
          class="nav-btn"
          :class="{ active: activeSection === 'recycle' }"
          @click="selectSection('recycle')"
        >
          <Trash2 :size="15" />
          <span>回收站</span>
        </button>
        <button
          type="button"
          class="nav-btn"
          :class="{ active: activeSection === 'account' }"
          @click="selectSection('account')"
        >
          <UserCog :size="15" />
          <span>账号设置</span>
        </button>
      </nav>

      <footer class="sidebar-footer">
        <div class="user-summary">
          <span class="user-avatar">{{ auth.username.slice(0, 1).toUpperCase() }}</span>
          <div class="user-meta">
            <span class="user-name mono">{{ auth.username }}</span>
            <span class="field-hint">网关会话已激活</span>
          </div>
        </div>
        <button type="button" class="btn btn-ghost btn-icon" title="退出登录" aria-label="退出登录" @click="handleQuickLogout">
          <LogOut :size="15" />
        </button>
      </footer>
    </aside>

    <main class="main-content">
      <ShortLinkPanel
        v-if="activeSection === 'links'"
        :active-group="activeGroup"
        :groups="groups"
        @links-changed="loadGroups"
        @request-create-group="openCreateGroup"
      />
      <RecycleBinPanel v-else-if="activeSection === 'recycle'" @links-changed="loadGroups" />
      <AccountPanel v-else @logged-out="handleLoggedOut" />
    </main>

    <AppDialog
      :open="groupDialogOpen"
      :title="groupDialogMode === 'create' ? '新建短链分组' : '重命名分组'"
      width="420px"
      @close="groupDialogOpen = false"
    >
      <form id="group-name-form" @submit.prevent="submitGroupDialog">
        <label class="field">
          <span class="field-label">分组名称（1~64 字符）</span>
          <input
            v-model="groupNameInput"
            class="input"
            type="text"
            maxlength="64"
            placeholder="如：市场投放、活动页"
            required
          />
        </label>
      </form>
      <template #footer>
        <button type="button" class="btn btn-secondary" @click="groupDialogOpen = false">取消</button>
        <button type="submit" form="group-name-form" class="btn btn-primary" :disabled="savingGroup">
          {{ savingGroup ? '提交中...' : '确定' }}
        </button>
      </template>
    </AppDialog>

    <AppDialog :open="deleteDialogOpen" title="确认删除分组" width="440px" @close="deleteDialogOpen = false">
      <div class="delete-dialog-content">
        <p class="confirm-text">
          确定删除分组 <strong>{{ pendingDeleteGroup?.name }}</strong>（<span class="mono">{{ pendingDeleteGroup?.gid }}</span>）吗？分组删除后不可恢复。
        </p>
        <p v-if="(pendingDeleteGroup?.shortLinkCount ?? 0) > 0" class="delete-notice">
          当前分组尚有 <strong class="tabular">{{ pendingDeleteGroup.shortLinkCount }}</strong> 条有效短链，请先将短链迁移到其他分组或移入回收站并彻底删除后再删除分组。
        </p>
        <p v-else class="field-hint">
          若该分组的回收站中仍存在未彻底删除的短链，系统也会拦截本次删除，请先清空回收站或迁移短链。
        </p>
      </div>
      <template #footer>
        <button type="button" class="btn btn-secondary" @click="deleteDialogOpen = false">取消</button>
        <button type="button" class="btn btn-danger" :disabled="deletingGroup" @click="confirmDeleteGroup">
          {{ deletingGroup ? '删除中...' : '确认删除' }}
        </button>
      </template>
    </AppDialog>
  </div>
</template>

<style scoped>
.workspace-layout {
  min-height: 100vh;
  display: grid;
  grid-template-columns: 272px minmax(0, 1fr);
}

.mobile-header {
  display: none;
}

.mobile-backdrop {
  display: none;
}

.sidebar {
  display: flex;
  flex-direction: column;
  padding: 16px 12px;
  background: var(--bg-sidebar);
  border-right: 1px solid var(--border-subtle);
  height: 100vh;
  position: sticky;
  top: 0;
}

.sidebar-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 6px 14px;
}

.brand-compact {
  display: inline-flex;
  align-items: center;
  gap: 8px;
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  border-radius: var(--radius-md);
  background: var(--accent-soft);
  color: var(--accent);
}

.brand-name {
  font-size: 0.9375rem;
  font-weight: 600;
  letter-spacing: -0.01em;
}

.mobile-close {
  display: none;
}

.sidebar-section {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.section-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 6px 8px;
}

.section-title {
  font-size: 0.75rem;
  font-weight: 600;
  color: var(--text-muted);
}

.group-skeletons {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 4px 6px;
}

.group-empty {
  padding: 12px 8px;
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.group-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
  overflow-y: auto;
}

.group-item {
  border-radius: var(--radius-md);
  transition: background-color var(--duration-fast) var(--ease-out);
}

.group-item:hover {
  background: var(--bg-hover);
}

.group-item.active {
  background: var(--accent-soft);
}

.group-main-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 8px 4px;
  border: none;
  background: transparent;
  cursor: pointer;
  text-align: left;
  color: var(--text-primary);
}

.group-item.active .group-main-btn {
  color: var(--accent-hover);
  font-weight: 600;
}

.group-icon {
  flex-shrink: 0;
  color: var(--text-muted);
}

.group-item.active .group-icon {
  color: var(--accent);
}

.group-name {
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-size: 0.875rem;
}

.group-count {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.group-item-actions {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 2px;
  padding: 0 6px 4px;
  opacity: 0.72;
}

.group-item:hover .group-item-actions,
.group-item.active .group-item-actions {
  opacity: 1;
}

.sidebar-divider {
  height: 1px;
  background: var(--border-subtle);
  margin: 10px 4px;
}

.sidebar-nav {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.nav-btn {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  height: 36px;
  padding: 0 10px;
  border: none;
  border-radius: var(--radius-md);
  background: transparent;
  color: var(--text-secondary);
  font-size: 0.875rem;
  font-weight: 500;
  cursor: pointer;
  transition:
    background-color var(--duration-fast) var(--ease-out),
    color var(--duration-fast) var(--ease-out);
}

.nav-btn:hover {
  background: var(--bg-hover);
  color: var(--text-primary);
}

.nav-btn.active {
  background: var(--accent-soft);
  color: var(--accent-hover);
  font-weight: 600;
}

.sidebar-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 12px;
  padding: 10px 6px 0;
  border-top: 1px solid var(--border-subtle);
}

.user-summary {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
}

.user-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  border-radius: var(--radius-pill);
  background: var(--accent);
  color: #ffffff;
  font-size: 0.8125rem;
  font-weight: 600;
  flex-shrink: 0;
}

.user-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.user-name {
  font-size: 0.8125rem;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.main-content {
  padding: 24px 28px;
  max-width: 1280px;
  width: 100%;
}

.confirm-text {
  margin: 0;
  color: var(--text-secondary);
  line-height: 1.6;
}

.delete-dialog-content {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.delete-notice {
  margin: 0;
  padding: 10px 12px;
  border-radius: var(--radius-md);
  border: 1px solid #fde68a;
  background: var(--warning-bg);
  color: var(--warning-text);
  font-size: 0.8125rem;
  line-height: 1.5;
}

@media (max-width: 860px) {
  .workspace-layout {
    grid-template-columns: 1fr;
  }

  .mobile-header {
    display: flex;
    align-items: center;
    justify-content: space-between;
    padding: 10px 14px;
    background: var(--bg-surface);
    border-bottom: 1px solid var(--border-subtle);
    position: sticky;
    top: 0;
    z-index: 20;
  }

  .mobile-backdrop {
    display: block;
    position: fixed;
    inset: 0;
    background: rgba(17, 24, 39, 0.35);
    z-index: 30;
  }

  .sidebar {
    position: fixed;
    top: 0;
    left: 0;
    bottom: 0;
    width: 280px;
    z-index: 40;
    transform: translateX(-100%);
    transition: transform var(--duration-normal) var(--ease-out);
  }

  .sidebar.open {
    transform: translateX(0);
  }

  .mobile-close {
    display: inline-flex;
  }

  .main-content {
    padding: 16px;
  }
}
</style>
