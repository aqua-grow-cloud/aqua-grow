import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

const notReady = () => import('../components/NotReadyPage.vue')

export const routes: RouteRecordRaw[] = [
  { path: '/', name: 'overview', component: () => import('../features/overview/OverviewPage.vue') },
  // /expenses/new opens the form, filled in from the address
  { path: '/expenses/:form(new)?', name: 'expenses', component: () => import('../features/expenses/ExpensesPage.vue') },
  { path: '/leases', name: 'leases', component: notReady, props: { title: 'Leases' } },
  { path: '/pay', name: 'pay', component: notReady, props: { title: 'Employees and pay' } },
  { path: '/service-companies', name: 'service-companies', component: notReady, props: { title: 'Service companies' } },
  { path: '/reports', name: 'reports', component: () => import('../features/reports/ReportsPage.vue') },
  { path: '/:path(.*)*', redirect: '/' },
]

/** Made after sign-in: the history reads the address when it is created, and would write the callback back. */
export const createAppRouter = () => createRouter({ history: createWebHistory(), routes })
