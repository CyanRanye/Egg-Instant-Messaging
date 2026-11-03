<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>用户数据看板</h2>
        <span class="adm-page-hint">数据每 60 秒自动刷新</span>
      </div>

      <div class="adm-stats">
        <div class="adm-stat" style="--i: 0">
          <span class="adm-stat-icon"><i class="fas fa-users"></i></span>
          <div class="adm-stat-body">
            <div class="adm-stat-label">已注册用户</div>
            <div class="adm-stat-value">{{ totalUsers }}</div>
          </div>
        </div>
        <div class="adm-stat ok" style="--i: 1">
          <span class="adm-stat-icon"><i class="fas fa-tower-broadcast"></i></span>
          <div class="adm-stat-body">
            <div class="adm-stat-label">在线用户</div>
            <div class="adm-stat-value">{{ onlineUsers }}</div>
          </div>
        </div>
      </div>

      <div class="adm-grid-2">
        <div class="adm-card fill" style="--i: 2">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-chart-line"></i> 年龄分布</h3>
          </div>
          <div class="adm-chart">
            <canvas ref="ageChartRef"></canvas>
          </div>
        </div>
        <div class="adm-card fill" style="--i: 3">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-venus-mars"></i> 性别分布</h3>
          </div>
          <div class="adm-chart">
            <canvas ref="genderChartRef"></canvas>
          </div>
        </div>
      </div>

      <div class="adm-grid-2">
        <div class="adm-card fill" style="--i: 4">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-map-location-dot"></i> 地区分布</h3>
          </div>
          <div class="adm-chart">
            <canvas ref="regionChartRef"></canvas>
          </div>
        </div>
        <div class="adm-card fill" style="--i: 5">
          <div class="adm-card-head">
            <h3 class="adm-card-title"><i class="fas fa-calendar-plus"></i> 注册时间分布</h3>
          </div>
          <div class="adm-chart">
            <canvas ref="joinDateChartRef"></canvas>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { Chart, registerables } from 'chart.js'
import 'chartjs-adapter-luxon'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

Chart.register(...registerables)

const router = useRouter()

const totalUsers = ref(0)
const onlineUsers = ref(0)

const ageChartRef = ref(null)
const genderChartRef = ref(null)
const regionChartRef = ref(null)
const joinDateChartRef = ref(null)

let ageChart = null
let genderChart = null
let regionChart = null
let joinDateChart = null
let refreshInterval = null

function checkAdminLogin() {
  const token = getAccessToken()
  if (!token) {
    router.push('/admin-login')
    return false
  }
  return true
}

async function fetchDashboardData() {
  const token = getAccessToken()
  if (!token) return

  try {
    const response = await api.get('/admin/users/dashboard')
    if (response.ok) {
      const data = await response.json()
      updateDashboard(data)
    } else {
      console.error('获取数据失败:', response.status)
    }
  } catch (error) {
    console.error('获取数据时出错:', error)
  }
}

function updateDashboard(data) {
  totalUsers.value = data.totalUsers
  onlineUsers.value = data.onlineUsers

  renderAgeChart(data.ageDistribution)
  renderGenderChart(data.genderDistribution)
  renderRegionChart(data.regionDistribution)
  renderJoinDateChart(data.joinDateDistribution)
}

function destroyChart(chart) {
  if (chart) {
    chart.destroy()
  }
}

function renderAgeChart(ageData) {
  destroyChart(ageChart)
  const canvas = ageChartRef.value
  if (!canvas) return

  const labels = Object.keys(ageData)
  const values = Object.values(ageData)

  ageChart = new Chart(canvas, {
    type: 'line',
    data: {
      labels: labels,
      datasets: [{
        label: '用户人数',
        data: values,
        backgroundColor: 'rgba(47, 107, 255, 0.16)',
        borderColor: '#2f6bff',
        borderWidth: 2,
        tension: 0.4,
        fill: true
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      animation: { duration: 900, easing: 'easeOutQuart' },
      plugins: {
        legend: {
          position: 'top'
        },
        tooltip: {
          callbacks: {
            label: function (context) {
              return `人数: ${context.raw}`
            }
          }
        }
      },
      scales: {
        y: {
          beginAtZero: true,
          ticks: {
            precision: 0
          }
        }
      }
    }
  })
}

function renderGenderChart(genderData) {
  destroyChart(genderChart)
  const canvas = genderChartRef.value
  if (!canvas) return

  const labels = Object.keys(genderData)
  const values = Object.values(genderData)

  genderChart = new Chart(canvas, {
    type: 'doughnut',
    data: {
      labels: labels,
      datasets: [{
        data: values,
        backgroundColor: [
          'rgba(47, 107, 255, 0.78)',
          'rgba(126, 166, 255, 0.72)',
          'rgba(215, 227, 252, 0.95)'
        ],
        borderColor: [
          '#2f6bff',
          '#7ea6ff',
          '#c7d8fb'
        ],
        borderWidth: 1
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      animation: { duration: 900, easing: 'easeOutQuart' },
      plugins: {
        legend: {
          position: 'right'
        },
        tooltip: {
          callbacks: {
            label: function (context) {
              const label = context.label || ''
              const value = context.raw || 0
              const total = context.dataset.data.reduce((a, b) => a + b, 0)
              const percentage = Math.round((value / total) * 100)
              return `${label}: ${value} (${percentage}%)`
            }
          }
        }
      }
    }
  })
}

function renderRegionChart(regionData) {
  destroyChart(regionChart)
  const canvas = regionChartRef.value
  if (!canvas) return

  const labels = Object.keys(regionData)
  const values = Object.values(regionData)

  const bgColors = [
    'rgba(47, 107, 255, 0.78)',
    'rgba(91, 140, 255, 0.7)',
    'rgba(126, 166, 255, 0.66)',
    'rgba(169, 196, 255, 0.62)',
    'rgba(211, 224, 255, 0.85)'
  ]
  const borderColors = [
    '#2f6bff',
    '#5b8cff',
    '#7ea6ff',
    '#a9c4ff',
    '#c7d8fb'
  ]

  regionChart = new Chart(canvas, {
    type: 'bar',
    data: {
      labels: labels,
      datasets: [{
        label: '用户人数',
        data: values,
        backgroundColor: bgColors.slice(0, labels.length),
        borderColor: borderColors.slice(0, labels.length),
        borderWidth: 1
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      plugins: {
        legend: { display: false }
      },
      scales: {
        y: {
          beginAtZero: true,
          ticks: { precision: 0 }
        }
      }
    }
  })
}

function renderJoinDateChart(joinDateData) {
  destroyChart(joinDateChart)
  const canvas = joinDateChartRef.value
  if (!canvas) return

  const sortedDates = Object.keys(joinDateData).sort((a, b) => new Date(a) - new Date(b))
  const labels = sortedDates
  const values = sortedDates.map(date => joinDateData[date])

  joinDateChart = new Chart(canvas, {
    type: 'line',
    data: {
      labels: labels,
      datasets: [{
        label: '注册人数',
        data: values,
        backgroundColor: 'rgba(47, 107, 255, 0.16)',
        borderColor: '#2f6bff',
        borderWidth: 2,
        tension: 0.4,
        fill: true
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
      animation: { duration: 900, easing: 'easeOutQuart' },
      plugins: {
        legend: {
          position: 'top'
        }
      },
      scales: {
        x: {
          type: 'time',
          time: {
            unit: 'month',
            tooltipFormat: 'YYYY-MM-DD',
            displayFormats: {
              month: 'MMM YYYY'
            }
          },
          title: {
            display: true,
            text: '日期'
          }
        },
        y: {
          beginAtZero: true,
          ticks: {
            precision: 0
          },
          title: {
            display: true,
            text: '人数'
          }
        }
      }
    }
  })
}

onMounted(() => {
  if (!checkAdminLogin()) return

  fetchDashboardData()
  refreshInterval = setInterval(fetchDashboardData, 60000)
})

onUnmounted(() => {
  if (refreshInterval) clearInterval(refreshInterval)

  destroyChart(ageChart)
  destroyChart(genderChart)
  destroyChart(regionChart)
  destroyChart(joinDateChart)
})
</script>
