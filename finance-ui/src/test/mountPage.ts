import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import { expect, vi } from 'vitest'
import type { Component, Plugin } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'

/** Retries nothing, except where a query asks to itself, and then at once. */
export const newQueryClient = () => new QueryClient({ defaultOptions: { queries: { retry: false, retryDelay: 0 } } })

/** Waits until the page says this: a query that retries fails a moment later. */
export const shows = (words: string) => vi.waitFor(() => expect(document.body.textContent).toContain(words))

/**
 * Mounts a page with the app's plugins: real Vuetify, a fresh store, and any others given. The query cache is fresh too,
 * unless one is given to go from page to page with, or to refresh as the browser does when its window gets focus.
 */
export async function mountPage(page: Component, plugins: Plugin[] = [], queryClient = newQueryClient()) {
  const wrapper = mount(page, {
    attachTo: document.body,
    global: {
      plugins: [
        createVuetify({ components, directives }), createPinia(), [VueQueryPlugin, { queryClient }], ...plugins,
      ],
    },
  })
  await flushPromises()
  return wrapper
}

/** An element anywhere in the page, dialogs included (Vuetify moves them to the body). */
export function find(selector: string): HTMLElement | null {
  return document.body.querySelector<HTMLElement>(selector)
}

/** A promise the test settles when it chooses. */
export function deferred<T>() {
  let resolve: (value: T) => void = () => {}
  const promise = new Promise<T>((done) => { resolve = done })
  return { promise, resolve }
}

/** The input of the open dialog's field with this label. */
export const dialogInput = (label: string) => inputIn('.v-dialog', label)

/** The input of the field with this label, inside the element that matches. */
export function inputIn(within: string, label: string): HTMLInputElement | HTMLTextAreaElement {
  const field = [...document.body.querySelectorAll(`${within} .v-input`)]
    .find((element) => element.querySelector('label')?.textContent?.trim() === label)
  if (!field) {
    throw new Error(`No field labelled ${label}`)
  }
  return field.querySelector<HTMLInputElement | HTMLTextAreaElement>('input, textarea')!
}

/** Types into the open dialog's field with this label. */
export const typeInto = (label: string, value: string) => typeIn('.v-dialog', label, value)

/** Types into the field with this label, inside the element that matches. */
export async function typeIn(within: string, label: string, value: string) {
  const element = inputIn(within, label)
  element.value = value
  element.dispatchEvent(new Event('input'))
  await flushPromises()
}

/** The last of a list, which must not be empty. */
export function last<T>(items: T[]): T {
  if (items.length === 0) {
    throw new Error('The list is empty')
  }
  return items[items.length - 1]!
}

/** Clicks an element, which must be there, and waits for what follows. */
export async function click(selector: string) {
  const element = find(selector)
  if (!element) {
    throw new Error(`Nothing matches ${selector}`)
  }
  element.click()
  await flushPromises()
}

/** Chooses a value in the select with this label; the last one mounted, so an open dialog's before the page's. */
export async function choose(wrapper: VueWrapper, label: string, value: unknown) {
  const selects = wrapper.findAllComponents({ name: 'VSelect' }).filter((select) => select.props('label') === label)
  last(selects).vm.$emit('update:modelValue', value)
  await flushPromises()
}

/** A router that stays in memory, at this address. */
export async function routerAt(path: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/expenses/:form(new)?', component: { template: '<div />' } },
      { path: '/leases/new', component: { template: '<div />' } },
      { path: '/pay/employees/:id', component: { template: '<div />' } },
      { path: '/service-companies/bills/:id/correct', component: { template: '<div />' } },
      { path: '/leases/:id', component: { template: '<div />' } },
      { path: '/:path(.*)*', component: { template: '<div />' } },
    ],
  })
  await router.push(path)
  return router
}
