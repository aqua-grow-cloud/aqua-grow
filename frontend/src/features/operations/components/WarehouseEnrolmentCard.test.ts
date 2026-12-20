import { describe, it, expect, vi, beforeEach } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { QueryClient, VueQueryPlugin } from '@tanstack/vue-query'
import WarehouseEnrolmentCard from './WarehouseEnrolmentCard.vue'
import { useAquaStore } from '@/stores/useAquaStore'
import { vuetifyStubs } from '@/test/vuetifyStubs'

const http = vi.hoisted(() => ({ get: vi.fn(), post: vi.fn() }))
vi.mock('@/api/axios-instance', () => ({ AXIOS_INSTANCE: http }))

const overview = (changes: object = {}) => ({
  data: {
    configured: true, reachable: true, companyStatus: 'NOT_ENROLLED', enrolled: false, switchedOn: false,
    availability: [], accesses: [], companyName: null, ...changes,
  },
})

async function mountCard(role: 'Admin' | 'Manager' | 'Operator' = 'Manager') {
  useAquaStore().setUserRole(role)
  const wrapper = mount(WarehouseEnrolmentCard, {
    global: { plugins: [[VueQueryPlugin, { queryClient: new QueryClient() }]], stubs: vuetifyStubs },
  })
  await flushPromises()
  return wrapper
}

describe('WarehouseEnrolmentCard', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.resetAllMocks()
    http.get.mockResolvedValue(overview())
    http.post.mockResolvedValue(overview({ companyStatus: 'REQUESTED' }))
  })

  it('shows nothing without a warehouse, or when it cannot be asked', async () => {
    http.get.mockResolvedValue(overview({ configured: false, reachable: false, companyStatus: null }))
    expect((await mountCard()).text()).toBe('')
    http.get.mockRejectedValue(new Error('Network Error'))
    expect((await mountCard()).text()).toBe('')
  })

  it('shows nothing to an operator', async () => {
    expect((await mountCard('Operator')).text()).toBe('')
  })

  it.each(['NOT_ENROLLED', 'REJECTED'])('lets a %s company ask under the name given', async (companyStatus) => {
    http.get.mockResolvedValue(overview({ companyStatus }))
    const wrapper = await mountCard()
    http.get.mockResolvedValue(overview({ companyStatus: 'REQUESTED' }))

    await wrapper.find('input[aria-label="Company name"]').setValue('  Blue Farm ')
    await wrapper.find('form').trigger('submit')
    await flushPromises()

    expect(http.post).toHaveBeenCalledWith('/api/feed-access/enrolment', { name: 'Blue Farm' })
    expect(wrapper.text()).toContain('Waiting for the warehouse to approve')
  })

  it('fills in the name the login has', async () => {
    http.get.mockResolvedValue(overview({ companyName: 'Blue Farm' }))
    const input = (await mountCard()).find('input[aria-label="Company name"]')
    expect((input.element as HTMLInputElement).value).toBe('Blue Farm')
  })

  it('says a request was turned down', async () => {
    http.get.mockResolvedValue(overview({ companyStatus: 'REJECTED' }))
    expect((await mountCard()).text()).toContain('turned down')
  })

  it.each([
    ['REQUESTED', 'Waiting for the warehouse to approve'],
    ['ENROLLED', 'Enrolled'],
    ['ACTIVE', 'Switched on'],
    ['SUSPENDED', 'Suspended'],
  ])('tells a %s company where it stands, with nothing to ask', async (companyStatus, text) => {
    http.get.mockResolvedValue(overview({ companyStatus }))
    const wrapper = await mountCard()
    expect(wrapper.text()).toContain(text)
    expect(wrapper.find('form').exists()).toBe(false)
  })

  it('offers nothing while the warehouse cannot be reached', async () => {
    http.get.mockResolvedValue(overview({ reachable: false, companyStatus: null }))
    const wrapper = await mountCard()
    expect(wrapper.text()).toContain('The feed warehouse cannot be reached.')
    expect(wrapper.find('form').exists()).toBe(false)
  })
})
