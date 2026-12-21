<template>
  <div class="menu-page">
    <div class="menu-head">
      <div>
        <h2>动态菜单</h2>
        <p>菜单树存储在 sys_menu，侧边栏按当前用户权限实时过滤。修改后刷新页面或保存后立即生效。</p>
      </div>
      <div class="head-actions">
        <el-button :loading="loading" @click="loadMenus">刷新</el-button>
        <el-button type="primary" @click="openCreate()">新增顶级菜单</el-button>
      </div>
    </div>

    <el-card shadow="never" class="menu-card">
      <el-table v-loading="loading" :data="menus" row-key="id" default-expand-all
                :tree-props="{ children: 'children' }" size="small">
        <el-table-column prop="name" label="菜单名称" min-width="160" />
        <el-table-column prop="path" label="路由路径" min-width="160">
          <template #default="{ row }">{{ row.path || '-' }}</template>
        </el-table-column>
        <el-table-column prop="permissionCode" label="权限码" min-width="150">
          <template #default="{ row }">{{ row.permissionCode || '-' }}</template>
        </el-table-column>
        <el-table-column prop="component" label="组件" min-width="130" show-overflow-tooltip />
        <el-table-column prop="sortOrder" label="排序" width="70" />
        <el-table-column label="可见" width="70">
          <template #default="{ row }">
            <el-tag size="small" :type="row.visible ? 'success' : 'info'">{{ row.visible ? '是' : '否' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="70">
          <template #default="{ row }">
            <el-tag size="small" :type="row.status ? 'success' : 'danger'">{{ row.status ? '启用' : '停用' }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="190" fixed="right">
          <template #default="{ row }">
            <el-button text size="small" @click="openCreate(row)">新增子菜单</el-button>
            <el-button text size="small" @click="openEdit(row)">编辑</el-button>
            <el-button text size="small" type="danger" @click="removeMenu(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-dialog v-model="dialogVisible" :title="form.id ? '编辑菜单' : '新增菜单'" width="520px">
      <el-form label-width="88px">
        <el-form-item label="上级菜单">
          <el-select v-model="form.parentId" clearable placeholder="不选表示顶级菜单" style="width: 100%">
            <el-option v-for="option in parentOptions" :key="option.id"
                       :label="`${'　'.repeat(option.depth)}${option.name}`" :value="option.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="菜单名称">
          <el-input v-model="form.name" placeholder="如 课程管理" />
        </el-form-item>
        <el-form-item label="路由路径">
          <el-input v-model="form.path" placeholder="如 /admin/courses，分组菜单可留空" />
        </el-form-item>
        <el-form-item label="组件标识">
          <el-input v-model="form.component" placeholder="如 admin/Courses（预留动态路由）" />
        </el-form-item>
        <el-form-item label="权限码">
          <el-input v-model="form.permissionCode" placeholder="为空表示登录即可见；如 system:ops" />
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="form.icon" placeholder="Element Plus 图标名或自定义标识" />
        </el-form-item>
        <el-form-item label="排序">
          <el-input-number v-model="form.sortOrder" :min="0" :max="9999" />
        </el-form-item>
        <el-form-item label="可见">
          <el-switch v-model="form.visible" active-text="可见" inactive-text="隐藏" />
        </el-form-item>
        <el-form-item label="状态">
          <el-switch v-model="form.status" active-text="启用" inactive-text="停用" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="submit">保存</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { createAdminMenu, deleteAdminMenu, listAdminMenus, updateAdminMenu } from '../../api'

const menus = ref([])
const loading = ref(false)
const saving = ref(false)
const dialogVisible = ref(false)
const form = reactive({
  id: null,
  parentId: null,
  name: '',
  path: '',
  component: '',
  icon: '',
  sortOrder: 0,
  permissionCode: '',
  visible: true,
  status: true
})

function flatten(nodes, depth = 0, result = []) {
  for (const node of nodes || []) {
    result.push({ id: node.id, name: node.name, depth })
    flatten(node.children, depth + 1, result)
  }
  return result
}

const flatMenus = computed(() => flatten(menus.value))

function collectIds(node) {
  const ids = [node.id]
  for (const child of node.children || []) ids.push(...collectIds(child))
  return ids
}

const parentOptions = computed(() => {
  if (!form.id) return flatMenus.value
  const current = findMenu(menus.value, form.id)
  const excluded = new Set(current ? collectIds(current) : [form.id])
  return flatMenus.value.filter(option => !excluded.has(option.id))
})

function findMenu(nodes, id) {
  for (const node of nodes || []) {
    if (node.id === id) return node
    const found = findMenu(node.children, id)
    if (found) return found
  }
  return null
}

async function loadMenus() {
  loading.value = true
  try {
    const res = await listAdminMenus()
    menus.value = res.data || []
  } finally {
    loading.value = false
  }
}

function resetForm() {
  Object.assign(form, {
    id: null, parentId: null, name: '', path: '', component: '', icon: '',
    sortOrder: 0, permissionCode: '', visible: true, status: true
  })
}

function openCreate(parent) {
  resetForm()
  form.parentId = parent?.id ?? null
  form.sortOrder = (parent?.children?.length || 0) * 10
  dialogVisible.value = true
}

function openEdit(row) {
  Object.assign(form, {
    id: row.id,
    parentId: row.parentId ?? null,
    name: row.name || '',
    path: row.path || '',
    component: row.component || '',
    icon: row.icon || '',
    sortOrder: row.sortOrder ?? 0,
    permissionCode: row.permissionCode || '',
    visible: row.visible !== false,
    status: row.status !== false
  })
  dialogVisible.value = true
}

async function submit() {
  if (!form.name?.trim()) {
    ElMessage.warning('请填写菜单名称')
    return
  }
  saving.value = true
  try {
    const payload = {
      parentId: form.parentId === '' || form.parentId === undefined ? null : form.parentId,
      name: form.name,
      path: form.path,
      component: form.component,
      icon: form.icon,
      sortOrder: form.sortOrder,
      permissionCode: form.permissionCode,
      visible: form.visible,
      status: form.status
    }
    if (form.id) await updateAdminMenu(form.id, payload)
    else await createAdminMenu(payload)
    dialogVisible.value = false
    ElMessage.success('菜单已保存')
    await loadMenus()
    window.dispatchEvent(new Event('menu-changed'))
  } finally {
    saving.value = false
  }
}

async function removeMenu(row) {
  try {
    await ElMessageBox.confirm(`确定删除菜单「${row.name}」吗？有子菜单时需先删除子菜单。`, '删除菜单', { type: 'warning' })
  } catch {
    return
  }
  await deleteAdminMenu(row.id)
  ElMessage.success('菜单已删除')
  await loadMenus()
  window.dispatchEvent(new Event('menu-changed'))
}

onMounted(loadMenus)
</script>

<style scoped>
.menu-page { display: flex; flex-direction: column; gap: 16px; }
.menu-head { display: flex; align-items: flex-end; justify-content: space-between; gap: 16px; }
.menu-head h2 { font-size: 18px; margin-bottom: 4px; }
.menu-head p { color: #64748b; font-size: 12px; }
.head-actions { display: flex; gap: 8px; }
.menu-card { border: 1px solid #e2e8f0; }
</style>
