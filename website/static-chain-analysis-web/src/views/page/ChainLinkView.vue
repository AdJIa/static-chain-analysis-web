<template>
  <div class="chain-link-view">
    <el-card class="search-card">
      <el-form :inline="true" :model="searchForm" class="demo-form-inline">
        <el-form-item label="任务ID">
          <el-input v-model="searchForm.taskId" placeholder="请输入任务ID" style="width: 200px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="loadChainLinks" :loading="loading">查询</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card class="chart-card" v-if="chainLinks.length > 0">
      <template #header>
        <div class="card-header">
          <span>调用链路可视化</span>
          <el-select v-model="currentLinkIndex" placeholder="选择链路" style="width: 300px" @change="renderChart">
            <el-option
              v-for="(link, index) in chainLinks"
              :key="link.link.id"
              :label="`${getLinkLabel(link)}`"
              :value="index"
            />
          </el-select>
        </div>
      </template>
      <v-chart class="chart" :option="chartOption" autoresize />
    </el-card>

    <el-empty v-if="!loading && chainLinks.length === 0" description="暂无数据" />
  </div>
</template>

<script setup lang="ts">
import { ref, reactive, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { use } from 'echarts/core'
import { CanvasRenderer } from 'echarts/renderers'
import { GraphChart } from 'echarts/charts'
import VChart from 'vue-echarts'
import {
  TitleComponent,
  TooltipComponent,
  LegendComponent,
} from 'echarts/components'
import service from '@/axios/request'
import ReportUrl from '@/url/ReportUrl'
import { ElMessage } from 'element-plus'

use([
  CanvasRenderer,
  GraphChart,
  TitleComponent,
  TooltipComponent,
  LegendComponent,
])

const route = useRoute()

interface ChainNode {
  id: number
  className: string
  methodName: string
  nodeType: number  // 0=中间节点，1=改动的接口，2=受影响的接口
  sequenceNum: number
}

interface ChainEdge {
  fromNodeId: number
  toNodeId: number
}

interface ChainLink {
  link: {
    id: number
    taskId: number
    changedMethod: string
    affectedApi: string
    apiType: string
    apiUri: string
  }
  nodes: ChainNode[]
  edges: ChainEdge[]
}

const searchForm = reactive({
  taskId: ''
})

const loading = ref(false)
const chainLinks = ref<ChainLink[]>([])
const currentLinkIndex = ref(0)
const chartOption = ref({})

const getLinkLabel = (link: ChainLink) => {
  return `${link.link.changedMethod} → ${link.link.affectedApi} (${link.link.apiType})`
}

const loadChainLinks = async () => {
  if (!searchForm.taskId) {
    ElMessage.warning('请输入任务ID')
    return
  }

  loading.value = true
  try {
    const response = await service.post(ReportUrl.getChainLinks, null, {
      params: {
        taskId: searchForm.taskId
      }
    })
    
    if (response && response.data) {
      chainLinks.value = response.data
      if (chainLinks.value.length > 0) {
        currentLinkIndex.value = 0
        renderChart()
      } else {
        ElMessage.info('未找到调用链路数据')
      }
    } else {
      ElMessage.error('获取数据失败')
    }
  } catch (error: any) {
    console.error('获取调用链路失败:', error)
    ElMessage.error('获取调用链路失败: ' + (error.response?.data?.message || error.message))
  } finally {
    loading.value = false
  }
}

const renderChart = () => {
  if (chainLinks.value.length === 0 || currentLinkIndex.value < 0) {
    return
  }

  const currentLink = chainLinks.value[currentLinkIndex.value]
  const nodes = currentLink.nodes
  const edges = currentLink.edges

  // 调试信息
  console.log('渲染图表 - 链路数据:', {
    linkId: currentLink.link.id,
    nodeCount: nodes.length,
    edgeCount: edges.length,
    nodes: nodes,
    edges: edges
  })

  // 创建节点映射
  const nodeMap = new Map<number, ChainNode>()
  const echartsNodeIdMap = new Map<number, string>()
  const echartsIdToOriginalId = new Map<string, number>()
  nodes.forEach(node => {
    nodeMap.set(node.id, node)
  })
  
  // 验证边的有效性
  const validEdges = edges.filter(edge => {
    const fromExists = nodeMap.has(edge.fromNodeId)
    const toExists = nodeMap.has(edge.toNodeId)
    if (!fromExists || !toExists) {
      console.warn('无效的边:', edge, 'fromExists:', fromExists, 'toExists:', toExists)
    }
    return fromExists && toExists
  })
  
  if (validEdges.length === 0 && edges.length > 0) {
    console.error('所有边都无效！节点ID:', Array.from(nodeMap.keys()), '边的ID:', edges.map(e => [e.fromNodeId, e.toNodeId]))
    ElMessage.warning('边数据与节点ID不匹配，请检查数据')
  }
  
  // 边的方向说明：
  // path顺序：受影响的接口(seq 0) → 中间节点(seq 1) → 改动的接口(seq 2)
  // 但实际调用关系：受影响的接口(入口)调用中间节点，中间节点调用改动的接口
  // 所以正确的调用方向应该是：sequenceNum 小的 → sequenceNum 大的
  // 数据库中存储的边方向应该是正确的，不需要反转
  // 直接使用原始边的方向
  const correctedEdges = validEdges

  // 转换为 ECharts 格式
  const echartsNodes = nodes.map(node => {
    const nodeId = node.id.toString()
    echartsNodeIdMap.set(node.id, nodeId)
    echartsIdToOriginalId.set(nodeId, node.id)
    const label = `${node.className}\n${node.methodName}`
    let color = '#91cc75'  // 默认绿色（中间节点）
    let category = 'middle'
    
    if (node.nodeType === 1) {
      // 改动的接口 - 红色
      color = '#ee6666'
      category = 'changed'
    } else if (node.nodeType === 2) {
      // 受影响的接口 - 蓝色
      color = '#5470c6'
      category = 'affected'
    }

    return {
      id: nodeId,
      name: label,
      value: node.sequenceNum,
      category: category,
      symbolSize: node.nodeType !== 0 ? 50 : 40,
      itemStyle: {
        color: color
      },
      label: {
        show: true,
        fontSize: 12,
        fontWeight: node.nodeType !== 0 ? 'bold' : 'normal'
      },
      dataOriginalId: node.id
    }
  })

  // 创建边的映射，用于显示调用标识
  const edgeMap = new Map<string, { from: ChainNode, to: ChainNode }>()
  
  const echartsEdges = correctedEdges.map(edge => {
    // 确保ID类型一致（都是数字）
    const fromNodeId = Number(edge.fromNodeId)
    const toNodeId = Number(edge.toNodeId)
    
    const fromNode = nodeMap.get(fromNodeId)
    const toNode = nodeMap.get(toNodeId)
    
    if (!fromNode || !toNode) {
      console.error('边的节点不存在:', {
        edge,
        fromNodeId,
        toNodeId,
        fromNode,
        toNode,
        availableNodeIds: Array.from(nodeMap.keys())
      })
      return null
    }
    
    const fromEchartsId = echartsNodeIdMap.get(fromNodeId)
    const toEchartsId = echartsNodeIdMap.get(toNodeId)

    if (!fromEchartsId || !toEchartsId) {
      console.error('找不到对应的ECharts节点:', {
        fromNodeId,
        toNodeId,
        echartsNodeIds: echartsNodes.map(n => n.id)
      })
      return null
    }

    const edgeKey = `${fromEchartsId}-${toEchartsId}`
    edgeMap.set(edgeKey, { from: fromNode, to: toNode })
    
    const edgeConfig = {
      source: fromEchartsId,
      target: toEchartsId,
      // 添加标签显示调用关系
      label: {
        show: true,
        formatter: (params: any) => {
          // 显示调用方向
          const fromNode = nodeMap.get(fromNodeId)
          const toNode = nodeMap.get(toNodeId)
          if (fromNode && toNode) {
            // 简化显示：只显示"→"
            return '→'
          }
          return '调用'
        },
        fontSize: 12,
        color: '#666',
        backgroundColor: 'rgba(255, 255, 255, 0.8)',
        padding: [2, 4],
        borderRadius: 3
      },
      lineStyle: {
        color: '#5470c6',
        width: 3,
        curveness: 0.3,
        type: 'solid',
        opacity: 0.8
      },
      // 添加箭头符号，箭头指向被调用方（target）
      // symbol: [起点符号, 终点符号]，箭头在终点
      symbol: ['none', 'arrow'],
      symbolSize: [0, 12],
      // 鼠标悬停样式
      emphasis: {
        lineStyle: {
          width: 5,
          color: '#ff6b6b',
          opacity: 1
        },
        label: {
          fontSize: 14,
          color: '#ff6b6b'
        }
      }
    }
    
    console.log('创建ECharts边:', {
      from: `${fromNode.className}#${fromNode.methodName}`,
      to: `${toNode.className}#${toNode.methodName}`,
      source: edgeConfig.source,
      target: edgeConfig.target,
      sourceType: typeof edgeConfig.source,
      targetType: typeof edgeConfig.target
    })
    return edgeConfig
  }).filter(edge => edge !== null)  // 过滤掉null值
  
  console.log('ECharts边的数量:', echartsEdges.length)

  // 最终检查
  console.log('最终ECharts配置:', {
    nodeCount: echartsNodes.length,
    edgeCount: echartsEdges.length,
    edges: echartsEdges
  })
  
  chartOption.value = {
    title: {
      text: '调用链路图',
      subtext: `${currentLink.link.changedMethod} → ${currentLink.link.affectedApi}`,
      left: 'center'
    },
    tooltip: {
      trigger: 'item',
      formatter: (params: any) => {
        if (params.dataType === 'node') {
          const originalId = echartsIdToOriginalId.get(params.data.id?.toString?.() ?? '')
          const node = nodeMap.get(originalId ?? Number(params.data.id))
          if (node) {
            return `
              <div style="padding: 10px;">
                <div><b>类名:</b> ${node.className}</div>
                <div><b>方法名:</b> ${node.methodName}</div>
                <div><b>节点类型:</b> ${getNodeTypeName(node.nodeType)}</div>
                <div><b>顺序:</b> ${node.sequenceNum}</div>
              </div>
            `
          }
        } else if (params.dataType === 'edge') {
          const sourceId = params.data.source?.toString?.()
          const targetId = params.data.target?.toString?.()
          const edgeInfo = sourceId && targetId ? edgeMap.get(`${sourceId}-${targetId}`) : null
          if (edgeInfo) {
            return `
              <div style="padding: 10px;">
                <div><b>调用关系:</b></div>
                <div>${edgeInfo.from.className}.${edgeInfo.from.methodName}</div>
                <div>↓ 调用 ↓</div>
                <div>${edgeInfo.to.className}.${edgeInfo.to.methodName}</div>
              </div>
            `
          }
          return '调用关系'
        }
        return params.name
      }
    },
    legend: {
      data: ['改动的接口', '受影响的接口', '中间节点'],
      bottom: 10
    },
    series: [
      {
        type: 'graph',
        layout: 'force',
        categories: [
          { name: 'changed', itemStyle: { color: '#ee6666' } },
          { name: 'affected', itemStyle: { color: '#5470c6' } },
          { name: 'middle', itemStyle: { color: '#91cc75' } }
        ],
        roam: true,
        data: echartsNodes,
        links: echartsEdges,
        label: {
          show: true,
          position: 'right',
          formatter: '{b}'
        },
        labelLayout: {
          hideOverlap: true
        },
        lineStyle: {
          color: '#5470c6',
          width: 2,
          curveness: 0.3,
          type: 'solid'
        },
        edgeLabel: {
          show: true,
          fontSize: 10,
          color: '#666'
        },
        emphasis: {
          focus: 'adjacency',
          lineStyle: {
            width: 4,
            color: '#ff6b6b'
          },
          edgeLabel: {
            fontSize: 12,
            color: '#ff6b6b'
          }
        },
        force: {
          repulsion: 3000,
          gravity: 0.02,
          edgeLength: [150, 250],
          layoutAnimation: true
        }
      }
    ]
  }
}

const getNodeTypeName = (nodeType: number) => {
  switch (nodeType) {
    case 1:
      return '改动的接口'
    case 2:
      return '受影响的接口'
    default:
      return '中间节点'
  }
}

// 页面加载时检查是否有 taskId 参数，如果有则自动查询
onMounted(() => {
  const taskIdParam = route.query.taskId
  if (taskIdParam) {
    searchForm.taskId = taskIdParam as string
    loadChainLinks()
  }
})
</script>

<style scoped>
.chain-link-view {
  padding: 20px;
}

.search-card {
  margin-bottom: 20px;
}

.chart-card {
  min-height: 600px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.chart {
  height: 600px;
  width: 100%;
}
</style>