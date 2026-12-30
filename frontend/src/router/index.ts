import {createRouter, createWebHistory} from 'vue-router'
import {financeAppLink, isFinanceOn} from '../features/finance/api/financeClient'

/** Once finance keeps the money, old bookmarks of a money page lead to the page that took its place. */
const toFinanceApp = (path: string) => () => {
    if (!isFinanceOn()) return true
    window.location.replace(financeAppLink(path))
    return false
}

/** Made after sign-in: the history reads the address when it is created, and would write the callback back. */
export const createAppRouter = () => createRouter({
    history: createWebHistory(),
    routes: [
        {
            path: '/',
            name: 'dashboard',
            component: () => import('../features/operations/DashboardPage.vue')
        },
        {
            path: '/ponds',
            name: 'ponds',
            component: () => import('../features/ponds/PondsPage.vue')
        },
        {
            path: '/batches',
            name: 'batches',
            component: () => import('../features/batches/BatchesPage.vue')
        },
        {
            path: '/batches/:id',
            name: 'batch-detail',
            component: () => import('../features/batches/BatchDetailPage.vue')
        },
        {
            path: '/operations',
            name: 'operations',
            component: () => import('../features/operations/OperationsPage.vue')
        },
        {
            path: '/operations/sample-logs',
            name: 'sample-logs-history',
            component: () => import('../features/operations/SampleLogsPage.vue')
        },
        {
            path: '/operations/monitoring-logs',
            name: 'monitoring-logs-history',
            component: () => import('../features/operations/MonitoringLogsPage.vue')
        },
        {
            path: '/harvest',
            name: 'harvest',
            component: () => import('../features/harvesting/HarvestPage.vue')
        },
        {
            path: '/harvest/simulation',
            name: 'harvest-simulation',
            component: () => import('../features/harvesting/HarvestSimulationPage.vue')
        },
        {
            path: '/payroll',
            name: 'payroll',
            beforeEnter: toFinanceApp('/pay'),
            component: () => import('../features/payroll/PayrollPage.vue')
        },
        {
            path: '/finance',
            name: 'finance',
            beforeEnter: toFinanceApp('/income'),
            component: () => import('../features/finance/FinancePage.vue')
        },
        {
            path: '/settings',
            name: 'settings',
            component: () => import('../features/settings/SettingsPage.vue')
        },
        {
            // Bookmarks of the removed inventory pages
            path: '/:removed(suppliers|feed-stock|feed-orders)',
            redirect: '/'
        }
    ]
})
