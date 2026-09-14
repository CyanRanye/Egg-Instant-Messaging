<template>
  <div class="dashboard-container">
    <div class="dashboard-header">
      <h2>用户数据看板</h2>
      <span class="dashboard-refresh-hint">数据每60秒自动刷新</span>
    </div>

    <div class="dashboard-stats">
      <div class="dashboard-stat-card">
        <h3>已注册用户</h3>
        <div class="dashboard-stat-value">{{ totalUsers }}</div>
      </div>
      <div class="dashboard-stat-card dashboard-stat-card-green">
        <h3>在线用户</h3>
        <div class="dashboard-stat-value">{{ onlineUsers }}</div>
      </div>
    </div>

    <div class="dashboard-chart-row">
      <div class="dashboard-chart-box">
        <h2>年龄分布</h2>
        <div class="dashboard-chart-wrapper">
          <canvas ref="ageChartRef"></canvas>
        </div>
      </div>
      <div class="dashboard-chart-box">
        <h2>性别分布</h2>
        <div class="dashboard-chart-wrapper">
          <canvas ref="genderChartRef"></canvas>
        </div>
      </div>
    </div>

    <div class="dashboard-chart-row">
      <div class="dashboard-chart-box">
        <h2>地区分布</h2>
        <div class="dashboard-chart-wrapper">
          <canvas ref="regionChartRef"></canvas>
        </div>
      </div>
      <div class="dashboard-chart-box">
        <h2>注册时间分布</h2>
        <div class="dashboard-chart-wrapper">
          <canvas ref="joinDateChartRef"></canvas>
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
    const response = await api.get('/pw/users/dashboard')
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
        backgroundColor: 'rgba(52, 152, 219, 0.2)',
        borderColor: 'rgba(52, 152, 219, 1)',
        borderWidth: 2,
        tension: 0.4,
        fill: true
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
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
          'rgba(52, 152, 219, 0.6)',
          'rgba(231, 76, 60, 0.6)',
          'rgba(149, 165, 166, 0.6)'
        ],
        borderColor: [
          'rgba(52, 152, 219, 1)',
          'rgba(231, 76, 60, 1)',
          'rgba(149, 165, 166, 1)'
        ],
        borderWidth: 1
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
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
    'rgba(54, 162, 235, 0.7)',
    'rgba(255, 99, 132, 0.7)',
    'rgba(75, 192, 192, 0.7)',
    'rgba(255, 159, 64, 0.7)',
    'rgba(153, 102, 255, 0.7)'
  ]
  const borderColors = [
    'rgba(54, 162, 235, 1)',
    'rgba(255, 99, 132, 1)',
    'rgba(75, 192, 192, 1)',
    'rgba(255, 159, 64, 1)',
    'rgba(153, 102, 255, 1)'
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
        backgroundColor: 'rgba(46, 204, 113, 0.2)',
        borderColor: 'rgba(46, 204, 113, 1)',
        borderWidth: 2,
        tension: 0.4,
        fill: true
      }]
    },
    options: {
      responsive: true,
      maintainAspectRatio: false,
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

<style scoped>
.dashboard-container {
  max-width: 1400px;
  margin: 0 auto;
  padding: 20px;
  height: 100%;
  overflow-y: auto;
  box-sizing: border-box;
}

.dashboard-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 30px;
}

.dashboard-header h2 {
  margin: 0;
  font-size: 1.4rem;
  color: #2c3e50;
}

.dashboard-refresh-hint {
  font-size: 13px;
  color: #95a5a6;
}

.dashboard-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 25px;
  margin-bottom: 40px;
}

.dashboard-stat-card {
  background: linear-gradient(135deg, #fff 0%, #f5f7fa 100%);
  border-radius: 12px;
  padding: 25px;
  box-shadow: 0 8px 15px rgba(0, 0, 0, 0.05);
  text-align: center;
  transition: all 0.3s ease;
  border-left: 5px solid #3498db;
}

.dashboard-stat-card:hover {
  transform: translateY(-5px);
  box-shadow: 0 12px 20px rgba(0, 0, 0, 0.1);
}

.dashboard-stat-card-green {
  border-left-color: #2ecc71;
}

.dashboard-stat-card h3 {
  margin-top: 0;
  color: #7f8c8d;
  font-weight: 600;
  font-size: 1.1rem;
}

.dashboard-stat-value {
  font-size: 2.8rem;
  font-weight: 700;
  color: #2c3e50;
  margin: 15px 0;
  background: linear-gradient(90deg, #3498db, #2ecc71);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.dashboard-chart-row {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(500px, 1fr));
  gap: 30px;
  margin-bottom: 30px;
}

.dashboard-chart-box {
  background: #fff;
  border-radius: 12px;
  padding: 25px;
  box-shadow: 0 8px 15px rgba(0, 0, 0, 0.05);
  transition: all 0.3s ease;
  border-top: 3px solid #3498db;
  display: flex;
  flex-direction: column;
}

.dashboard-chart-box:hover {
  box-shadow: 0 12px 20px rgba(0, 0, 0, 0.1);
}

.dashboard-chart-box h2 {
  margin-top: 0;
  color: #2c3e50;
  font-size: 1.4rem;
  padding-bottom: 15px;
  border-bottom: 1px solid #eee;
  flex-shrink: 0;
}

.dashboard-chart-wrapper {
  flex: 1;
  position: relative;
  min-height: 350px;
}

.dashboard-chart-wrapper canvas {
  width: 100% !important;
  height: 100% !important;
}

@media (max-width: 1200px) {
  .dashboard-chart-row {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 768px) {
  .dashboard-stats,
  .dashboard-chart-row {
    grid-template-columns: 1fr;
  }

  .dashboard-stat-card {
    padding: 20px;
  }

  .dashboard-stat-value {
    font-size: 2.2rem;
  }
}
</style>