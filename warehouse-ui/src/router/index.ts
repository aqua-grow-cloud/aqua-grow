import { createRouter, createWebHistory } from 'vue-router'

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'usage', component: () => import('../features/usage/UsagePage.vue') },
    { path: '/access', name: 'access', component: () => import('../features/access/AccessPage.vue') },
    { path: '/stock', name: 'stock', component: () => import('../features/stock/StockPage.vue') },
    { path: '/orders', name: 'orders', component: () => import('../features/orders/OrdersPage.vue') },
    { path: '/suppliers', name: 'suppliers', component: () => import('../features/suppliers/SuppliersPage.vue') },
    { path: '/companies', name: 'companies', component: () => import('../features/companies/CompaniesPage.vue') },
    { path: '/:path(.*)*', redirect: '/' },
  ],
})

export default router
