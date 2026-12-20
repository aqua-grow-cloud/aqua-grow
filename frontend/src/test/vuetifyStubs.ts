const box = { template: '<div><slot /></div>' }

const field = {
  props: ['modelValue', 'label', 'items'],
  emits: ['update:modelValue'],
  template: '<input :aria-label="label" :data-items="JSON.stringify(items)" :value="modelValue" '
    + '@input="$emit(\'update:modelValue\', $event.target.value)" />',
}

/** A multiple combobox holding the one value typed into it. */
const combobox = {
  ...field,
  template: field.template.replace("$event.target.value)", "[$event.target.value])"),
}

/** Just enough of Vuetify to click through a form. */
export const vuetifyStubs = {
  'v-card': box, 'v-card-title': box, 'v-card-text': box, 'v-card-actions': box, 'v-row': box, 'v-col': box,
  'v-table': { template: '<table><slot /></table>' },
  'v-list': box, 'v-list-item': box, 'v-list-item-title': box, 'v-list-item-subtitle': box,
  'v-chip': box, 'v-badge': true, 'v-icon': true, 'v-divider': true, 'v-spacer': true,
  'v-progress-circular': true, 'v-progress-linear': true, 'v-btn-toggle': box,
  'v-alert': { template: '<div role="alert"><slot /></div>' },
  'v-btn': { template: '<button><slot /></button>' },
  'v-form': { emits: ['submit'], template: '<form @submit="$emit(\'submit\', $event)"><slot /></form>' },
  'v-dialog': { props: ['modelValue'], template: '<div v-if="modelValue"><slot /></div>' },
  'v-text-field': field, 'v-select': field, 'v-combobox': combobox,
}
