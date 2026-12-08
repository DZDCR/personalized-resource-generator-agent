<!-- Web应用界面设计 + Web全文检索 -->
<template>
    <div>
        <el-card shadow="never" style="margin-bottom: var(--space-2)">
            <template #header>
                多智能体资源生成
            </template>
            <div style="display: flex; gap: var(--space-1); align-items: center">
                <el-input v-model="topic" placeholder="输入学习主题（如：递归算法）" style="width: 300px" />
                <el-button type="primary" :loading="resourceStore.generating" @click="handleGenerate">
                    生成全套资源
                </el-button>
                <el-button @click="resourceStore.refresh; loadData()">刷新列表</el-button>
            </div>
        </el-card>

        <WsProgress :taskId="resourceStore.currentTaskId" />

        <!-- 引入封装的状态组件，替换原生v‑loading、el‑empty -->
        <PageStatus :status="pageStatus" @retry="loadData">
            <el-table :data="resourceStore.list" stripe>
                <el-table-column prop="id" label="ID" width="70" />
                <el-table-column prop="type" label="类型" width="140">
                    <template #default="{ row }">
                        <el-tag :type="tagType(row.type)">{{ row.type }}</el-tag>
                    </template>
                </el-table-column>
                <el-table-column prop="topic" label="主题" />
                <el-table-column prop="difficulty" label="难度" width="100" />
                <el-table-column label="创建时间" width="180">
                    <template #default="{ row }">
                        {{ row.createdAt ? new Date(row.createdAt).toLocaleString() : '-' }}
                    </template>
                </el-table-column>
            </el-table>
        </PageStatus>

    </div>
</template>

<script setup>
    import { ref, watch } from 'vue'
    import { useResourceStore } from '../stores/resourceStore'
    import WsProgress from '../components/WsProgress.vue'
    // 导入全局状态组件
    import PageStatus from '@/components/PageStatus.vue'

    const resourceStore = useResourceStore()
    const topic = ref('')
    // 页面四状态：loading / empty / error / normal
    const pageStatus = ref('loading')

    function tagType(type) {
        const map = { DOC: '', MINDMAP: 'success', QUIZ: 'warning', READING: 'info', VIDEO_SCRIPT: 'danger', CODE: 'primary' }
        return map[type] || ''
    }

    async function handleGenerate() {
        if (!topic.value.trim()) return
        await resourceStore.generate(topic.value)
        loadData()
    }

    // 核心：更新页面状态
    async function loadData() {
        pageStatus.value = 'loading'
        try {
            await resourceStore.refresh()
            if (resourceStore.list.length === 0) {
                pageStatus.value = 'empty'
            } else {
                pageStatus.value = 'normal'
            }
        } catch (err) {
            console.error('加载资源失败', err)
            pageStatus.value = 'error'
        }
    }

    // 监听列表变化，自动切换状态
    watch(() => resourceStore.list, () => {
        if (pageStatus.value !== 'loading') {
            pageStatus.value = resourceStore.list.length > 0 ? 'normal' : 'empty'
        }
    }, { deep: true })

    // 页面初始化加载
    loadData()
</script>
