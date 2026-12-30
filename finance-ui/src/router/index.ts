import { createRouter, createWebHistory, type RouteRecordRaw } from 'vue-router'

export const routes: RouteRecordRaw[] = [
  { path: '/', name: 'overview', component: () => import('../features/overview/OverviewPage.vue') },
  { path: '/income', name: 'income', component: () => import('../features/income/IncomePage.vue') },
  // /expenses/new opens the form, filled in from the address
  { path: '/expenses/:form(new)?', name: 'expenses', component: () => import('../features/expenses/ExpensesPage.vue') },
  { path: '/leases', name: 'leases', component: () => import('../features/leases/LeasesPage.vue') },
  // ?renew=<id> fills the form in from that lease
  { path: '/leases/new', name: 'new-lease', component: () => import('../features/leases/LeaseFormPage.vue') },
  { path: '/leases/:id', name: 'lease', component: () => import('../features/leases/LeaseDetailPage.vue') },
  { path: '/pay', name: 'pay', component: () => import('../features/pay/PayPage.vue') },
  // ?month=2026-12 opens that month
  { path: '/pay/run', name: 'pay-run', component: () => import('../features/pay/PayRunPage.vue') },
  { path: '/pay/employees/:id', name: 'employee', component: () => import('../features/pay/EmployeePage.vue') },
  { path: '/service-companies', name: 'service-companies', component: () => import('../features/companies/CompaniesPage.vue') },
  // ?company=<id>&month=2026-12 fills the form in
  { path: '/service-companies/bills/new', name: 'new-bill', component: () => import('../features/companies/BillFormPage.vue') },
  { path: '/service-companies/bills/:id/correct', name: 'correct-bill', component: () => import('../features/companies/BillFormPage.vue') },
  { path: '/reports', name: 'reports', component: () => import('../features/reports/ReportsPage.vue') },
  { path: '/:path(.*)*', redirect: '/' },
]

/** Made after sign-in: the history reads the address when it is created, and would write the callback back. */
export const createAppRouter = () => createRouter({ history: createWebHistory(), routes })
