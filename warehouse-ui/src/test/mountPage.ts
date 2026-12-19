import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { createVuetify } from 'vuetify'
import * as components from 'vuetify/components'
import * as directives from 'vuetify/directives'
import type { Component, Plugin } from 'vue'

/** Mounts a page with the app's plugins: real Vuetify, a fresh query cache and store, and any others given. */
export async function mountPage(page: Component, plugins: Plugin[] = []) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } })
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
export function dialogInput(label: string): HTMLInputElement | HTMLTextAreaElement {
  const field = [...document.body.querySelectorAll('.v-dialog .v-input')]
    .find((element) => element.querySelector('label')?.textContent?.trim() === label)
  if (!field) {
    throw new Error(`No field labelled ${label}`)
  }
  return field.querySelector<HTMLInputElement | HTMLTextAreaElement>('input, textarea')!
}

/** Types into the open dialog's field with this label. */
export async function typeInto(label: string, value: string) {
  const element = dialogInput(label)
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
