<template>
  <div class="dict-page">
    <div class="dict-head">
      <div>
        <h2>数据字典</h2>
        <p>字典项由 MyBatis-Plus 维护，可用于资源类型、难度、状态等枚举配置。</p>
      </div>
      <el-button type="primary" @click="openCreateType">新增字典类型</el-button>
    </div>

    <div class="dict-grid">
      <el-card shadow="never" class="dict-card">
        <template #header>
          <div class="card-head">
            <span>字典类型</span>
            <el-button text size="small" :loading="loadingTypes" @click="loadTypes">刷新</el-button>
          </div>
        </template>
        <el-table v-loading="loadingTypes" :data="types" size="small" height="430" highlight-current-row
                  @current-change="selectType">
          <el-table-column prop="typeName" label="名称" min-width="110" />
          <el-table-column prop="typeCode" label="编码" min-width="110" />
          <el-table-column label="状态" width="70">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status ? 'success' : 'info'">{{ row.status ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button text size="small" @click.stop="openEditType(row)">编辑</el-button>
              <el-button text size="small" type="danger" @click.stop="removeType(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card shadow="never" class="dict-card">
        <template #header>
          <div class="card-head">
            <span>字典项 {{ selectedType ? `· ${selectedType.typeName}` : '' }}</span>
            <el-button type="primary" size="small" :disabled="!selectedType" @click="openCreateItem">新增字典项</el-button>
          </div>
        </template>
        <el-table v-loading="loadingItems" :data="items" size="small" height="430">
          <el-table-column prop="itemValue" label="值" min-width="100" />
          <el-table-column prop="itemLabel" label="显示名" min-width="100" />
          <el-table-column prop="sortOrder" label="排序" width="70" />
          <el-table-column label="状态" width="70">
            <template #default="{ row }">
              <el-tag size="small" :type="row.status ? 'success' : 'info'">{{ row.status ? '启用' : '停用' }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="remark" label="备注" min-width="110" show-overflow-tooltip />
          <el-table-column label="操作" width="100">
            <template #default="{ row }">
              <el-button text size="small" @click="openEditItem(row)">编辑</el-button>
              <el-button text size="small" type="danger" @click="removeItem(row)">删除</el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-card>
    </div>

    <el-dialog v-model="typeDialogVisible" :title="typeForm.id ? '编辑字典类型' : '新增字典类型'" width="460px">
      <el-form label-width="80px">
        <el-form-item label="编码">
          <el-input v-model="typeForm.typeCode" :disabled="Boolean(typeForm.id)" placeholder="如 difficulty" />
        </el-form-item>
        <el-form-item label="名称">
          <el-input v-model="typeForm.typeName" placeholder="如 资源难度" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="typeForm.status" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="typeForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="typeDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitType">保存</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="itemDialogVisible" :title="itemForm.id ? '编辑字典项' : '新增字典项'" width="460px">
      <el-form label-width="80px">
        <el-form-item label="值">
          <el-input v-model="itemForm.itemValue" placeholder="如 hard" />
        </el-form-item>
        <el-form-item label="显示名">
          <el-input v-model="itemForm.itemLabel" placeholder="如 困难" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="itemForm.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="itemForm.status" active-text="启用" inactive-text="停用" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="itemForm.remark" type="textarea" :rows="2" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="itemDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submitItem">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  createDictItem,
  createDictType,
  deleteDictItem,
  deleteDictType,
  listDictItems,
  listDictTypes,
  updateDictItem,
  updateDictType
} from '../../api'

const types = ref([])
const items = ref([])
const selectedType = ref(null)
const loadingTypes = ref(false)
const loadingItems = ref(false)
const saving = ref(false)

const typeDialogVisible = ref(false)
const typeForm = reactive({ id: null, typeCode: '', typeName: '', status: true, remark: '' })
const itemDialogVisible = ref(false)
const itemForm = reactive({ id: null, itemValue: '', itemLabel: '', sortOrder: 0, status: true, remark: '' })

const selectedCode = computed(() => selectedType.value?.typeCode || '')

async function loadTypes() {
  loadingTypes.value = true
  try {
    const res = await listDictTypes()
    types.value = res.data || []
    if (selectedCode.value) {
      selectedType.value = types.value.find(type => type.typeCode === selectedCode.value) || null
    }
    if (!selectedType.value && types.value.length) {
      selectedType.value = types.value[0]
    }
    if (selectedType.value) await loadItems()
  } finally {
    loadingTypes.value = false
  }
}

async function loadItems() {
  if (!selectedCode.value) {
    items.value = []
    return
  }
  loadingItems.value = true
  try {
    const res = await listDictItems(selectedCode.value)
    items.value = res.data || []
  } finally {
    loadingItems.value = false
  }
}

function selectType(row) {
  if (!row) return
  selectedType.value = row
  loadItems()
}

function openCreateType() {
  Object.assign(typeForm, { id: null, typeCode: '', typeName: '', status: true, remark: '' })
  typeDialogVisible.value = true
}

function openEditType(row) {
  Object.assign(typeForm, { id: row.id, typeCode: row.typeCode, typeName: row.typeName, status: row.status, remark: row.remark || '' })
  typeDialogVisible.value = true
}

async function submitType() {
  saving.value = true
  try {
    const payload = { typeCode: typeForm.typeCode, typeName: typeForm.typeName, status: typeForm.status, remark: typeForm.remark }
    if (typeForm.id) await updateDictType(typeForm.id, payload)
    else await createDictType(payload)
    typeDialogVisible.value = false
    ElMessage.success('字典类型已保存')
    await loadTypes()
  } finally {
    saving.value = false
  }
}

async function removeType(row) {
  try {
    await ElMessageBox.confirm(`确定删除字典类型「${row.typeName}」及其全部字典项吗？`, '删除字典类型', { type: 'warning' })
  } catch {
    return
  }
  await deleteDictType(row.id)
  ElMessage.success('字典类型已删除')
  if (selectedType.value?.id === row.id) selectedType.value = null
  await loadTypes()
}

function openCreateItem() {
  Object.assign(itemForm, { id: null, itemValue: '', itemLabel: '', sortOrder: 0, status: true, remark: '' })
  itemDialogVisible.value = true
}

function openEditItem(row) {
  Object.assign(itemForm, {
    id: row.id, itemValue: row.itemValue, itemLabel: row.itemLabel,
    sortOrder: row.sortOrder, status: row.status, remark: row.remark || ''
  })
  itemDialogVisible.value = true
}

async function submitItem() {
  saving.value = true
  try {
    const payload = {
      itemValue: itemForm.itemValue, itemLabel: itemForm.itemLabel,
      sortOrder: itemForm.sortOrder, status: itemForm.status, remark: itemForm.remark
    }
    if (itemForm.id) await updateDictItem(itemForm.id, payload)
    else await createDictItem(selectedCode.value, payload)
    itemDialogVisible.value = false
    ElMessage.success('字典项已保存')
    await loadItems()
  } finally {
    saving.value = false
  }
}

async function removeItem(row) {
  try {
    await ElMessageBox.confirm(`确定删除字典项「${row.itemLabel}」吗？`, '删除字典项', { type: 'warning' })
  } catch {
    return
  }
  await deleteDictItem(row.id)
  ElMessage.success('字典项已删除')
  await loadItems()
}

onMounted(loadTypes)
</script>

<style scoped>
.dict-page { display: flex; flex-direction: column; gap: 16px; }
.dict-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 16px; }
.dict-head h2 { font-size: 18px; margin-bottom: 4px; }
.dict-head p { color: #64748b; font-size: 12px; }
.dict-grid { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1.25fr); gap: 16px; }
.dict-card { border: 1px solid #e2e8f0; }
.card-head { display: flex; align-items: center; justify-content: space-between; font-weight: 600; }
@media (max-width: 1000px) {
  .dict-grid { grid-template-columns: 1fr; }
}
</style>
