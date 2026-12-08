<script setup>
import { computed, reactive, ref, watch } from 'vue'
import {
  Check,
  Copy,
  ExternalLink,
  FileSpreadsheet,
  FolderPlus,
  Link2,
  Pencil,
  Plus,
  RefreshCw,
  Trash2
} from 'lucide-vue-next'
import AppDialog from '@/components/AppDialog.vue'
import {
  batchCreateShortLinks,
  createShortLink,
  pageShortLinks,
  saveRecycleBin,
  updateShortLink
} from '@/api/shortLink'
import { formatDateTimeForApi, formatDateTimeForInput } from '@/utils/format'
import { toast } from '@/utils/toast'

const props = defineProps({
  activeGroup: {
    type: Object,
    default: null
  },
  groups: {
    type: Array,
    default: () => []
  }
})

const emit = defineEmits(['links-changed', 'request-create-group'])

const loading = ref(false)
const submitting = ref(false)
const records = ref([])
const total = ref(0)
const current = ref(1)
const size = ref(10)
const pages = ref(0)
const copiedUri = ref('')

// Create dialog
const createOpen = ref(false)
const createForm = reactive({
  originUrl: '',
  describe: '',
  validDateType: 0,
  validDate: ''
})

// Batch create dialog
const batchOpen = ref(false)
const batchForm = reactive({
  originUrlsText: '',
  describesText: '',
  validDateType: 0,
  validDate: ''
})

// Edit dialog
const editOpen = ref(false)
const editForm = reactive({
  shortUri: '',
  fullShortUrl: '',
  originGid: '',
  gid: '',
  originUrl: '',
  validDateType: 0,
  validDate: '',
  describe: ''
})

const activeGid = computed(() => props.activeGroup?.gid || '')

watch(
  activeGid,
  (gid) => {
    current.value = 1
    if (gid) {
      fetchPage()
    } else {
      records.value = []
      total.value = 0
      pages.value = 0
    }
  },
  { immediate: true }
)

async function fetchPage() {
  if (!activeGid.value) return
  loading.value = true
  try {
    const data = await pageShortLinks({
      gid: activeGid.value,
      current: current.value,
      size: size.value
    })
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

function changeSize() {
  current.value = 1
  fetchPage()
}

async function copyShortUrl(item) {
  try {
    await navigator.clipboard.writeText(item.fullShortUrl)
    copiedUri.value = item.shortUri
    toast.success('已复制短链接')
    setTimeout(() => {
      if (copiedUri.value === item.shortUri) copiedUri.value = ''
    }, 1800)
  } catch {
    toast.error('复制失败，请手动复制')
  }
}

function openCreateDialog() {
  createForm.originUrl = ''
  createForm.describe = ''
  createForm.validDateType = 0
  createForm.validDate = ''
  createOpen.value = true
}

async function submitCreate() {
  const originUrl = createForm.originUrl.trim()
  if (!originUrl) {
    toast.error('请输入原始链接')
    return
  }
  if (createForm.validDateType === 1 && !createForm.validDate) {
    toast.error('请选择自定义有效期截止时间')
    return
  }
  submitting.value = true
  try {
    await createShortLink({
      originUrl,
      gid: activeGid.value,
      createdType: 1,
      validDateType: createForm.validDateType,
      validDate: createForm.validDateType === 1 ? formatDateTimeForApi(createForm.validDate) : null,
      describe: createForm.describe.trim() || null
    })
    createOpen.value = false
    toast.success('短链接创建成功')
    current.value = 1
    await fetchPage()
    emit('links-changed')
  } catch (err) {
    toast.error(err.message)
  } finally {
    submitting.value = false
  }
}

function openBatchDialog() {
  batchForm.originUrlsText = ''
  batchForm.describesText = ''
  batchForm.validDateType = 0
  batchForm.validDate = ''
  batchOpen.value = true
}

async function submitBatch() {
  const originUrls = batchForm.originUrlsText
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
  if (originUrls.length === 0 || originUrls.length > 100) {
    toast.error('请输入 1~100 条原始链接（每行一条）')
    return
  }
  const describesRaw = batchForm.describesText.trim()
  const describes = describesRaw
    ? batchForm.describesText.split(/\r?\n/).map((line) => line.trim())
    : null
  if (describes && describes.length !== originUrls.length) {
    toast.error(`描述行数（${describes.length}）必须与原始链接行数（${originUrls.length}）一致，或留空`)
    return
  }
  if (batchForm.validDateType === 1 && !batchForm.validDate) {
    toast.error('请选择自定义有效期截止时间')
    return
  }
  submitting.value = true
  try {
    await batchCreateShortLinks({
      originUrls,
      describes,
      gid: activeGid.value,
      createdType: 1,
      validDateType: batchForm.validDateType,
      validDate: batchForm.validDateType === 1 ? formatDateTimeForApi(batchForm.validDate) : null
    })
    batchOpen.value = false
    toast.success('批量创建完成，已开始下载 short-links.xlsx')
    current.value = 1
    await fetchPage()
    emit('links-changed')
  } catch (err) {
    toast.error(err.message)
  } finally {
    submitting.value = false
  }
}

function openEditDialog(item) {
  editForm.shortUri = item.shortUri
  editForm.fullShortUrl = item.fullShortUrl
  editForm.originGid = item.gid
  editForm.gid = item.gid
  editForm.originUrl = item.originUrl
  editForm.validDateType = item.validDateType ?? 0
  editForm.validDate = formatDateTimeForInput(item.validDate)
  editForm.describe = item.describe || ''
  editOpen.value = true
}

async function submitEdit() {
  if (!editForm.originUrl.trim()) {
    toast.error('原始链接不能为空')
    return
  }
  if (editForm.validDateType === 1 && !editForm.validDate) {
    toast.error('请选择自定义有效期截止时间')
    return
  }
  submitting.value = true
  try {
    await updateShortLink({
      shortUri: editForm.shortUri,
      fullShortUrl: editForm.fullShortUrl,
      originGid: editForm.originGid,
      gid: editForm.gid,
      originUrl: editForm.originUrl.trim(),
      validDateType: editForm.validDateType,
      validDate: editForm.validDateType === 1 ? formatDateTimeForApi(editForm.validDate) : null,
      describe: editForm.describe.trim() || null
    })
    editOpen.value = false
    toast.success('短链接已更新')
    await fetchPage()
    emit('links-changed')
  } catch (err) {
    toast.error(err.message)
  } finally {
    submitting.value = false
  }
}

async function moveToRecycleBin(item) {
  try {
    await saveRecycleBin({
      gid: item.gid,
      fullShortUrl: item.fullShortUrl,
      shortUri: item.shortUri
    })
    toast.success('已移入回收站')
    if (records.value.length === 1 && current.value > 1) {
      current.value -= 1
    }
    await fetchPage()
    emit('links-changed')
  } catch (err) {
    toast.error(err.message)
  }
}
</script>

<template>
  <section class="panel-shell">
    <div v-if="!activeGroup" class="panel empty-state">
      <span class="empty-state-icon">
        <FolderPlus :size="20" />
      </span>
      <h2 class="empty-state-title">还没有可用的短链分组</h2>
      <p class="empty-state-desc">短链接归属于分组管理。先创建一个分组，再开始生成或批量导入短链。</p>
      <button type="button" class="btn btn-primary" @click="emit('request-create-group')">
        <Plus :size="15" />
        新建第一个分组
      </button>
    </div>

    <template v-else>
      <header class="toolbar">
        <div class="toolbar-title-group">
          <h1 class="toolbar-title">{{ activeGroup.name }}</h1>
          <span class="badge badge-neutral mono">gid: {{ activeGroup.gid }}</span>
          <span class="field-hint tabular">共 {{ total }} 条有效短链</span>
        </div>

        <div class="toolbar-actions">
          <button type="button" class="btn btn-secondary" :disabled="loading" @click="fetchPage">
            <RefreshCw :size="14" />
            刷新
          </button>
          <button type="button" class="btn btn-secondary" @click="openBatchDialog">
            <FileSpreadsheet :size="14" />
            批量创建
          </button>
          <button type="button" class="btn btn-primary" @click="openCreateDialog">
            <Plus :size="15" />
            创建短链
          </button>
        </div>
      </header>

      <div class="panel table-panel">
        <div v-if="loading" class="skeleton-list">
          <div v-for="row in 5" :key="row" class="skeleton-row">
            <div class="skeleton" style="width: 18%"></div>
            <div class="skeleton" style="width: 28%"></div>
            <div class="skeleton" style="width: 30%"></div>
            <div class="skeleton" style="width: 14%"></div>
          </div>
        </div>

        <div v-else-if="records.length === 0" class="empty-state">
          <span class="empty-state-icon">
            <Link2 :size="20" />
          </span>
          <h2 class="empty-state-title">当前分组暂无短链接</h2>
          <p class="empty-state-desc">点击右上角“创建短链”生成单条短码，或用“批量创建”一次导出 Excel。</p>
          <button type="button" class="btn btn-primary" @click="openCreateDialog">
            <Plus :size="15" />
            立即创建短链
          </button>
        </div>

        <div v-else class="table-wrap">
          <table class="data-table">
            <thead>
              <tr>
                <th>描述</th>
                <th>短链接</th>
                <th>原始目标链接</th>
                <th>有效期</th>
                <th>创建时间</th>
                <th class="col-actions">操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in records" :key="item.id">
                <td class="cell-describe">{{ item.describe || '未填写描述' }}</td>
                <td>
                  <div class="short-link-cell">
                    <a
                      :href="item.fullShortUrl"
                      target="_blank"
                      rel="noopener noreferrer"
                      class="short-link-anchor mono"
                      :title="item.fullShortUrl"
                    >
                      {{ item.fullShortUrl }}
                      <ExternalLink :size="12" />
                    </a>
                    <button
                      type="button"
                      class="btn btn-ghost btn-icon"
                      :aria-label="`复制 ${item.shortUri}`"
                      title="复制短链接"
                      @click="copyShortUrl(item)"
                    >
                      <Check v-if="copiedUri === item.shortUri" :size="14" style="color: var(--success-text)" />
                      <Copy v-else :size="14" />
                    </button>
                  </div>
                </td>
                <td>
                  <span class="origin-url" :title="item.originUrl">{{ item.originUrl }}</span>
                </td>
                <td>
                  <span v-if="item.validDateType === 0 || !item.validDate" class="badge badge-success">
                    永久有效
                  </span>
                  <span v-else class="badge badge-warning mono tabular">{{ item.validDate }}</span>
                </td>
                <td class="mono tabular cell-time">{{ item.createTime || '-' }}</td>
                <td class="col-actions">
                  <div class="row-actions">
                    <button
                      type="button"
                      class="btn btn-ghost btn-sm"
                      @click="openEditDialog(item)"
                    >
                      <Pencil :size="13" />
                      编辑
                    </button>
                    <button
                      type="button"
                      class="btn btn-danger-ghost btn-sm"
                      @click="moveToRecycleBin(item)"
                    >
                      <Trash2 :size="13" />
                      回收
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
            <select v-model.number="size" class="select size-select" aria-label="每页条数" @change="changeSize">
              <option :value="10">10 条/页</option>
              <option :value="20">20 条/页</option>
              <option :value="50">50 条/页</option>
            </select>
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
    </template>

    <!-- 单条创建弹窗 -->
    <AppDialog :open="createOpen" title="创建短链接" @close="createOpen = false">
      <form id="create-link-form" class="dialog-form" @submit.prevent="submitCreate">
        <label class="field">
          <span class="field-label">原始链接（HTTP / HTTPS）</span>
          <input
            v-model="createForm.originUrl"
            class="input"
            type="url"
            placeholder="https://example.com/landing?source=demo"
            required
          />
        </label>

        <label class="field">
          <span class="field-label">描述信息（可选）</span>
          <input
            v-model="createForm.describe"
            class="input"
            type="text"
            maxlength="256"
            placeholder="如：官网首页推广"
          />
        </label>

        <div class="field-grid">
          <label class="field">
            <span class="field-label">有效期类型</span>
            <select v-model.number="createForm.validDateType" class="select">
              <option :value="0">永久有效</option>
              <option :value="1">自定义截止时间</option>
            </select>
          </label>
          <label v-if="createForm.validDateType === 1" class="field">
            <span class="field-label">过期时间</span>
            <input v-model="createForm.validDate" class="input" type="datetime-local" required />
          </label>
        </div>
      </form>
      <template #footer>
        <button type="button" class="btn btn-secondary" @click="createOpen = false">取消</button>
        <button type="submit" form="create-link-form" class="btn btn-primary" :disabled="submitting">
          {{ submitting ? '创建中...' : '确认创建' }}
        </button>
      </template>
    </AppDialog>

    <!-- 批量创建弹窗 -->
    <AppDialog :open="batchOpen" title="批量创建短链接并导出 Excel" width="580px" @close="batchOpen = false">
      <form id="batch-link-form" class="dialog-form" @submit.prevent="submitBatch">
        <label class="field">
          <span class="field-label">
            <span>原始链接列表（每行 1 条，最多 100 条）</span>
          </span>
          <textarea
            v-model="batchForm.originUrlsText"
            class="textarea mono"
            rows="5"
            placeholder="https://example.com/page-1&#10;https://example.com/page-2"
            required
          />
        </label>

        <label class="field">
          <span class="field-label">
            <span>对应描述（可选；若填写需与链接行数一一对应）</span>
          </span>
          <textarea
            v-model="batchForm.describesText"
            class="textarea"
            rows="3"
            placeholder="渠道一落地页&#10;渠道二落地页"
          />
        </label>

        <div class="field-grid">
          <label class="field">
            <span class="field-label">有效期类型</span>
            <select v-model.number="batchForm.validDateType" class="select">
              <option :value="0">永久有效</option>
              <option :value="1">自定义截止时间</option>
            </select>
          </label>
          <label v-if="batchForm.validDateType === 1" class="field">
            <span class="field-label">过期时间</span>
            <input v-model="batchForm.validDate" class="input" type="datetime-local" required />
          </label>
        </div>
      </form>
      <template #footer>
        <button type="button" class="btn btn-secondary" @click="batchOpen = false">取消</button>
        <button type="submit" form="batch-link-form" class="btn btn-primary" :disabled="submitting">
          {{ submitting ? '生成中...' : '批量创建并下载 .xlsx' }}
        </button>
      </template>
    </AppDialog>

    <!-- 编辑弹窗 -->
    <AppDialog :open="editOpen" title="编辑短链接" @close="editOpen = false">
      <form id="edit-link-form" class="dialog-form" @submit.prevent="submitEdit">
        <div class="field">
          <span class="field-label">短链接</span>
          <input :value="editForm.fullShortUrl" class="input mono" type="text" disabled />
        </div>

        <label class="field">
          <span class="field-label">原始链接</span>
          <input v-model="editForm.originUrl" class="input" type="url" required />
        </label>

        <label class="field">
          <span class="field-label">所属分组</span>
          <select v-model="editForm.gid" class="select">
            <option v-for="group in groups" :key="group.gid" :value="group.gid">
              {{ group.name }} ({{ group.gid }})
            </option>
          </select>
        </label>

        <label class="field">
          <span class="field-label">描述信息</span>
          <input v-model="editForm.describe" class="input" type="text" maxlength="256" />
        </label>

        <div class="field-grid">
          <label class="field">
            <span class="field-label">有效期类型</span>
            <select v-model.number="editForm.validDateType" class="select">
              <option :value="0">永久有效</option>
              <option :value="1">自定义截止时间</option>
            </select>
          </label>
          <label v-if="editForm.validDateType === 1" class="field">
            <span class="field-label">过期时间</span>
            <input v-model="editForm.validDate" class="input" type="datetime-local" required />
          </label>
        </div>
      </form>
      <template #footer>
        <button type="button" class="btn btn-secondary" @click="editOpen = false">取消</button>
        <button type="submit" form="edit-link-form" class="btn btn-primary" :disabled="submitting">
          {{ submitting ? '保存中...' : '保存修改' }}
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
  flex-wrap: wrap;
  gap: 12px;
}

.toolbar-title-group {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.toolbar-title {
  margin: 0;
  font-size: 1.25rem;
  font-weight: 600;
  letter-spacing: -0.02em;
}

.toolbar-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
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

.short-link-cell {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.short-link-anchor {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--accent);
  text-decoration: none;
  font-size: 0.8125rem;
}

.short-link-anchor:hover {
  text-decoration: underline;
  text-underline-offset: 3px;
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
  flex-wrap: wrap;
  gap: 12px;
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
  align-items: center;
  gap: 8px;
}

.size-select {
  width: auto;
  height: 28px;
  padding: 0 8px;
  font-size: 0.8125rem;
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
  padding: 18px 14px;
}

.skeleton-row {
  display: flex;
  align-items: center;
  gap: 16px;
}

.dialog-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.field-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

@media (max-width: 560px) {
  .field-grid {
    grid-template-columns: 1fr;
  }
}
</style>
