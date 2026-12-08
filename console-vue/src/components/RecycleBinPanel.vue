<script setup>
import { onMounted, ref } from 'vue'
import { ExternalLink, RefreshCw, RotateCcw, Trash2 } from 'lucide-vue-next'
import AppDialog from '@/components/AppDialog.vue'
import { pageRecycleBin, recoverRecycleBin, removeRecycleBin } from '@/api/shortLink'
import { toast } from '@/utils/toast'

const emit = defineEmits(['links-changed'])

const loading = ref(false)
const records = ref([])
const total = ref(0)
const current = ref(1)
const size = ref(10)
const pages = ref(0)

const confirmOpen = ref(false)
const pendingRemove = ref(null)
const removing = ref(false)

onMounted(fetchPage)

async function fetchPage() {
  loading.value = true
  try {
    const data = await pageRecycleBin({ current: current.value, size: size.value })
    records.value = data.records || []
    total.value = data.total ?? 0
    pages.value = data.pages ?? 0
  } catch (err) {
    toast.error(err.message)
  } finally {
    loading.value = false
  }
}

function changePage(nextPage) {
  if (nextPage < 1 || (pages.value > 0 && nextPage > pages.value)) return
  current.value = nextPage
  fetchPage()
}

async function handleRecover(item) {
  try {
    await recoverRecycleBin({
      gid: item.gid,
      fullShortUrl: item.fullShortUrl,
      shortUri: item.shortUri
    })
    toast.success('短链接已恢复启用')
    if (records.value.length === 1 && current.value > 1) {
      current.value -= 1
    }
    await fetchPage()
    emit('links-changed')
  } catch (err) {
    toast.error(err.message)
  }
}

function askRemove(item) {
  pendingRemove.value = item
  confirmOpen.value = true
}

async function confirmRemove() {
  if (!pendingRemove.value) return
  removing.value = true
  try {
    await removeRecycleBin({
      gid: pendingRemove.value.gid,
      fullShortUrl: pendingRemove.value.fullShortUrl,
      shortUri: pendingRemove.value.shortUri
    })
    confirmOpen.value = false
    pendingRemove.value = null
    toast.success('短链接已彻底删除')
    if (records.value.length === 1 && current.value > 1) {
      current.value -= 1
    }
    await fetchPage()
    emit('links-changed')
  } catch (err) {
    toast.error(err.message)
  } finally {
    removing.value = false
  }
}
</script>

<template>
  <section class="panel-shell">
    <header class="toolbar">
      <div class="toolbar-title-group">
        <h1 class="toolbar-title">回收站</h1>
        <span class="field-hint tabular">共 {{ total }} 条已停用短链</span>
      </div>
      <button type="button" class="btn btn-secondary" :disabled="loading" @click="fetchPage">
        <RefreshCw :size="14" />
        刷新
      </button>
    </header>

    <div class="panel table-panel">
      <div v-if="loading" class="skeleton-list">
        <div v-for="row in 4" :key="row" class="skeleton-row">
          <div class="skeleton" style="width: 24%"></div>
          <div class="skeleton" style="width: 34%"></div>
          <div class="skeleton" style="width: 14%"></div>
          <div class="skeleton" style="width: 18%"></div>
        </div>
      </div>

      <div v-else-if="records.length === 0" class="empty-state">
        <span class="empty-state-icon">
          <Trash2 :size="20" />
        </span>
        <h2 class="empty-state-title">回收站是空的</h2>
        <p class="empty-state-desc">在分组列表点击“回收”的短链接会暂存到这里，可随时恢复或彻底删除。</p>
      </div>

      <div v-else class="table-wrap">
        <table class="data-table">
          <thead>
            <tr>
              <th>描述</th>
              <th>短链接</th>
              <th>原始链接</th>
              <th>分组 ID</th>
              <th>创建时间</th>
              <th class="col-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="item in records" :key="item.id">
              <td class="cell-describe">{{ item.describe || '未填写描述' }}</td>
              <td>
                <a
                  :href="item.fullShortUrl"
                  target="_blank"
                  rel="noopener noreferrer"
                  class="short-link-anchor mono"
                >
                  {{ item.fullShortUrl }}
                  <ExternalLink :size="12" />
                </a>
              </td>
              <td>
                <span class="origin-url" :title="item.originUrl">{{ item.originUrl }}</span>
              </td>
              <td>
                <span class="badge badge-neutral mono">{{ item.gid }}</span>
              </td>
              <td class="mono tabular cell-time">{{ item.createTime || '-' }}</td>
              <td class="col-actions">
                <div class="row-actions">
                  <button type="button" class="btn btn-ghost btn-sm" @click="handleRecover(item)">
                    <RotateCcw :size="13" />
                    恢复
                  </button>
                  <button type="button" class="btn btn-danger-ghost btn-sm" @click="askRemove(item)">
                    <Trash2 :size="13" />
                    彻底删除
                  </button>
                </div>
              </td>
            </tr>
          </tbody>
        </table>
      </div>

      <footer v-if="total > 0" class="pagination-bar">
        <div class="pagination-info tabular">
          第 {{ current }} / {{ Math.max(pages, 1) }} 页 · 共 {{ total }} 条
        </div>
        <div class="pagination-controls">
          <button
            type="button"
            class="btn btn-secondary btn-sm"
            :disabled="current <= 1 || loading"
            @click="changePage(current - 1)"
          >
            上一页
          </button>
          <button
            type="button"
            class="btn btn-secondary btn-sm"
            :disabled="current >= pages || loading"
            @click="changePage(current + 1)"
          >
            下一页
          </button>
        </div>
      </footer>
    </div>

    <AppDialog :open="confirmOpen" title="确认彻底删除" width="420px" @close="confirmOpen = false">
      <p class="confirm-text">
        彻底删除后短链接 <strong class="mono">{{ pendingRemove?.shortUri }}</strong> 将无法恢复，确定继续吗？
      </p>
      <template #footer>
        <button type="button" class="btn btn-secondary" @click="confirmOpen = false">取消</button>
        <button type="button" class="btn btn-danger" :disabled="removing" @click="confirmRemove">
          {{ removing ? '删除中...' : '彻底删除' }}
        </button>
      </template>
    </AppDialog>
  </section>
</template>

<style scoped>
.panel-shell {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.toolbar-title-group {
  display: flex;
  align-items: center;
  gap: 10px;
}

.toolbar-title {
  margin: 0;
  font-size: 1.25rem;
  font-weight: 600;
  letter-spacing: -0.02em;
}

.table-panel {
  overflow: hidden;
}

.cell-describe {
  max-width: 180px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.short-link-anchor {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--text-secondary);
  text-decoration: none;
  font-size: 0.8125rem;
}

.short-link-anchor:hover {
  color: var(--accent);
}

.origin-url {
  display: inline-block;
  max-width: 260px;
  color: var(--text-secondary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  vertical-align: bottom;
}

.cell-time {
  font-size: 0.8125rem;
  color: var(--text-muted);
  white-space: nowrap;
}

.col-actions {
  text-align: right;
  white-space: nowrap;
}

.row-actions {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.pagination-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 14px;
  border-top: 1px solid var(--border-subtle);
  background: var(--bg-canvas);
}

.pagination-info {
  font-size: 0.8125rem;
  color: var(--text-muted);
}

.pagination-controls {
  display: flex;
  gap: 8px;
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 18px 14px;
}

.skeleton-row {
  display: flex;
  gap: 16px;
}

.confirm-text {
  margin: 0;
  color: var(--text-secondary);
  line-height: 1.6;
}
</style>
