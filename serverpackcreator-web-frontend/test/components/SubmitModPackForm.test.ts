import { beforeEach, describe, expect, it, vi } from 'vitest'
import { mount, flushPromises } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import SubmitModPackForm from '@/components/SubmitModPackForm.vue'
import { uploadAllowanceStore } from '@/stores/upload-allowance-store'
import { formatInstant } from '@/utils/format'

// Mock the axios boot-module so mounting the form never touches the network. The store imports
// `settings`; the form imports `modpacks`/`runConfigs`/`versions`. All resolve with empty-ish,
// well-shaped payloads so setup()/mounted() complete without firing error notifications; the upload
// allowance answers with five of five left.
vi.mock('@/boot/axios', () => ({
  settings: {
    get: vi.fn(() =>
      Promise.resolve({
        data: {
          clientsideMods: [], whitelistMods: [], supportedModloaders: [], version: '',
          devBuild: false, directoriesToInclude: [], directoriesToExclude: [],
          zipArchiveExclusions: [], exclusionFilter: '', isZipFileExclusionEnabled: true,
          isAutoExcludingModsEnabled: true, isMinecraftPreReleasesAvailabilityEnabled: false,
          aikarsFlags: '', language: ''
        }
      })
    )
  },
  modpacks: {
    get: vi.fn((url: string) => Promise.resolve({
      data: url === 'upload/allowance'
        ? { enabled: true, limit: 5, remaining: 5, resetsAt: null, retryAfterSeconds: null }
        : []
    })),
    postForm: vi.fn(() => Promise.resolve({ data: {} }))
  },
  runConfigs: { get: vi.fn(() => Promise.resolve({ data: [] })) },
  versions: {
    get: vi.fn(() =>
      Promise.resolve({ data: { minecraft: [], fabric: [], legacyFabric: [], quilt: [], forge: {}, neoForge: {} } })
    )
  }
}))

/**
 * Behavior tests for SubmitModPackForm — added retroactively as the characterization coverage the
 * component lacked when it was migrated to TypeScript. Mounts the real SFC against a mocked axios
 * boot-module and exercises its methods through the component instance.
 */
/** The allowance the mocked server answers with: five of five uploads left. */
const fullAllowance = { enabled: true, limit: 5, remaining: 5, resetsAt: null, retryAfterSeconds: null }

/** The server's answer to an upload it took: 202 with the id its status is followed by. */
function accepted(uploadId: string) {
  return { status: 202, data: { uploadId, state: 'SCANNING', answer: null } }
}

describe('SubmitModPackForm', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
  })

  async function mountForm() {
    const wrapper = mount(SubmitModPackForm)
    await flushPromises() // let setup()/mounted() axios promises settle before assertions
    return wrapper
  }

  /**
   * Submits an upload the server accepts and whose status, the first time it is asked, has ended in [state] with
   * [answer]; returns what the page told the user.
   */
  async function endedWith(state: string, answer: Record<string, unknown>) {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-1'))
    vi.mocked(modpacks.get).mockImplementation((url?: string) => Promise.resolve({
      data: url === 'upload/u-1'
        ? {
            uploadId: 'u-1', state, answer: {
              success: false, modPackId: null, runConfigId: null, serverPackId: null, status: 'ERROR', ...answer
            }
          }
        : url === 'upload/allowance' ? fullAllowance : []
    }))
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')
    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()
    const messages = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
    return { wrapper, messages }
  }

  /**
   * Regression test for the bug fixed during the TS migration: QFile's `@rejected` hands back an
   * ARRAY of rejected entries, so the previous `rejectedEntry.name` was always undefined and the
   * toast read "undefined is not a ZIP-file". It must now name the offending file.
   */
  it('onRejected names the rejected file in the notification', async () => {
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')

    wrapper.vm.onRejected([
      { failedPropValidation: 'accept', file: new File([], 'totally-not-a-zip.exe') }
    ])

    expect(notify).toHaveBeenCalledTimes(1)
    expect(notify).toHaveBeenCalledWith(
      expect.objectContaining({ message: 'totally-not-a-zip.exe is not a ZIP-file', type: 'negative' })
    )
  })

  /** Selecting a modloader points the version dropdown at that loader's versions and picks the first. */
  it('modloaderSelected wires the version list to the chosen loader', async () => {
    const wrapper = await mountForm()
    wrapper.vm.fabricVersions = ['0.16.0', '0.15.11']

    wrapper.vm.modloaderSelected('Fabric')

    expect(wrapper.vm.modloader).toBe('Fabric')
    expect(wrapper.vm.modloaderVersions).toEqual(['0.16.0', '0.15.11'])
    expect(wrapper.vm.modloaderVersion).toBe('0.16.0')
  })

  /** Picking a run configuration copies its fields into the form, flattening the arg/mod arrays. */
  it('selectedRunConfiguration populates the form from the stored config', async () => {
    const wrapper = await mountForm()
    wrapper.vm.runConfigurations = {
      rc1: {
        id: 'rc1',
        minecraftVersion: '1.20.1',
        modloader: 'Forge',
        modloaderVersion: '47.1.0',
        startArgs: ['-Xmx4G', '-Xms2G'],
        clientMods: ['optifine'],
        whitelistedMods: ['jei', 'jade']
      }
    }

    wrapper.vm.selectedRunConfiguration('rc1')

    expect(wrapper.vm.minecraftVersion).toBe('1.20.1')
    expect(wrapper.vm.modloader).toBe('Forge')
    expect(wrapper.vm.modloaderVersion).toBe('47.1.0')
    expect(wrapper.vm.startArgs).toBe('-Xmx4G, -Xms2G')
    expect(wrapper.vm.clientMods).toBe('optifine')
    expect(wrapper.vm.whiteListMods).toBe('jei, jade')
  })

  /** An unknown run-config id is a no-op (guards the strict-mode undefined lookup). */
  it('selectedRunConfiguration ignores an unknown id', async () => {
    const wrapper = await mountForm()
    wrapper.vm.minecraftVersion = 'untouched'

    wrapper.vm.selectedRunConfiguration('does-not-exist')

    expect(wrapper.vm.runConfigID).toBe('does-not-exist')
    expect(wrapper.vm.minecraftVersion).toBe('untouched')
  })

  // --- regeneration path -------------------------------------------------------------------------
  // Three defects were fixed here without a guard: both handlers read `modPackID`/`runConfigID` where
  // ZipResponse spells them `modPackId`/`runConfigId`, and the error handler read `error.data` rather
  // than `error.response.data`, which threw a TypeError from inside the catch block.

  it('keeps the ids the server actually returned after a successful regeneration', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce({
      data: { modPackId: 'mp-7', runConfigId: 'rc-9', success: true }
    })
    const wrapper = await mountForm()
    wrapper.vm.modPackID = 'stale'
    wrapper.vm.runConfigID = 'stale'

    await wrapper.vm.onSubmitRegeneration({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(wrapper.vm.modPackID).toBe('mp-7')
    expect(wrapper.vm.runConfigID).toBe('rc-9')
  })

  it('survives a regeneration failure that carries no response body', async () => {
    const { modpacks } = await import('@/boot/axios')
    // A network-level axios failure has no `response` at all; reading through it used to throw.
    vi.mocked(modpacks.postForm).mockRejectedValueOnce(new Error('Network Error'))
    const wrapper = await mountForm()
    wrapper.vm.modPackID = 'chosen'
    wrapper.vm.runConfigID = 'also-chosen'
    // Spied because the handler runs inside an unawaited .catch(): a TypeError there becomes an
    // unhandled rejection and simply leaves the fields untouched, which is indistinguishable from the
    // handler doing the right thing. resetForm runs AFTER the assignments, so it only happens if the
    // handler got through them.
    const resetForm = vi.spyOn(wrapper.vm, 'resetForm')

    await wrapper.vm.onSubmitRegeneration({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(resetForm).toHaveBeenCalled()
    expect(wrapper.vm.modPackID).toBe('chosen')
    expect(wrapper.vm.runConfigID).toBe('also-chosen')
  })

  it('shows the reason the server gives for refusing a regeneration', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockRejectedValueOnce({
      message: 'Request failed with status code 503',
      response: { status: 503, data: { message: 'ServerPackCreator is resetting. Try again in a few minutes.' } }
    })
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')

    await wrapper.vm.onSubmitRegeneration({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(notify).toHaveBeenCalledWith(expect.objectContaining({
      message: 'Request failed: ServerPackCreator is resetting. Try again in a few minutes.'
    }))
  })

  // --- upload path -------------------------------------------------------------------------------

  it('reports an upload failure that carries no response, and resets the form', async () => {
    const { modpacks } = await import('@/boot/axios')
    // An upload the server refuses early can end with the connection closed before any response arrives, as
    // can a network failure: axios then rejects with no `response` at all.
    vi.mocked(modpacks.postForm).mockRejectedValueOnce(new Error('Network Error'))
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')
    const resetForm = vi.spyOn(wrapper.vm, 'resetForm')
    wrapper.vm.progress = 0.5

    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(notify).toHaveBeenCalledWith(expect.objectContaining({ message: 'Upload failed: Network Error' }))
    expect(resetForm).toHaveBeenCalled()
    expect(wrapper.vm.progress).toBe(0)
  })

  it('reports the message of an upload that ended refused, naming the modpack it matched', async () => {
    const { messages } = await endedWith('REFUSED', { message: 'Modpack already exists.', modPackId: 'mp-1' })

    expect(messages).toContain('Upload failed: Modpack already exists. See Modpack ID: mp-1')
  })

  it('follows an accepted upload while it is scanned, and names its ids once it is stored', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const { modpacks } = await import('@/boot/axios')
      vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-2'))
      let asked = 0
      vi.mocked(modpacks.get).mockImplementation((url?: string) => {
        if (url !== 'upload/u-2') {
          return Promise.resolve({ data: url === 'upload/allowance' ? fullAllowance : [] })
        }
        asked++
        return Promise.resolve({
          data: asked < 2
            ? { uploadId: 'u-2', state: 'SCANNING', answer: null }
            : {
                uploadId: 'u-2', state: 'STORED', answer: {
                  message: 'File is being stored and will be queued for checks.', success: true, modPackId: 'mp-2',
                  runConfigId: 'rc-2', serverPackId: null, status: 'QUEUED'
                }
              }
        })
      })
      const wrapper = await mountForm()
      const notify = vi.spyOn(wrapper.vm.$q, 'notify')

      await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
      await flushPromises()

      expect(asked, 'the status was not asked once the upload was accepted').toBe(1)
      expect(wrapper.vm.uploading, 'the form stopped waiting while the upload was still scanned').toBe(true)
      await vi.advanceTimersByTimeAsync(3000)
      expect(asked).toBe(2)
      expect(notify).toHaveBeenCalledWith(
        expect.objectContaining({ message: expect.stringContaining('ModPack ID: mp-2') })
      )
      expect(wrapper.vm.uploading).toBe(false)
    } finally {
      vi.useRealTimers()
    }
  })

  it('says so when the server no longer knows an accepted upload', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-3'))
    vi.mocked(modpacks.get).mockImplementation((url?: string) => url === 'upload/u-3'
      ? Promise.reject({ message: 'Request failed with status code 404', response: { status: 404, data: '' } })
      : Promise.resolve({ data: url === 'upload/allowance' ? fullAllowance : [] }))
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')

    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(notify).toHaveBeenCalledWith(expect.objectContaining({
      message: 'The server no longer knows this upload, perhaps because it restarted. Please upload it again.'
    }))
    expect(wrapper.vm.uploading).toBe(false)
  })

  /** The status answer of upload [uploadId] once it is stored. */
  function storedStatus(uploadId: string) {
    return {
      data: {
        uploadId, state: 'STORED', answer: {
          message: 'File is being stored and will be queued for checks.', success: true, modPackId: 'mp-5',
          runConfigId: 'rc-5', serverPackId: null, status: 'QUEUED'
        }
      }
    }
  }

  /** A failed status poll as axios reports it: with a response for [status], without one for a network failure. */
  function pollFailure(status?: number) {
    return status === undefined
      ? { message: 'Network Error' }
      : { message: 'Request failed with status code ' + status, response: { status, data: '' } }
  }

  it('keeps following an upload whose status poll fails transiently, and reports it stored when it is', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const { modpacks } = await import('@/boot/axios')
      vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-5'))
      let asked = 0
      vi.mocked(modpacks.get).mockImplementation((url?: string) => {
        if (url !== 'upload/u-5') {
          return Promise.resolve({ data: url === 'upload/allowance' ? fullAllowance : [] })
        }
        asked++
        return asked === 1 ? Promise.reject(pollFailure(500)) : Promise.resolve(storedStatus('u-5'))
      })
      const wrapper = await mountForm()
      const notify = vi.spyOn(wrapper.vm.$q, 'notify')

      await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
      await flushPromises()
      const messagesAfterFailure = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
      await vi.advanceTimersByTimeAsync(3000)

      expect(messagesAfterFailure, 'a failed poll was reported to the user').toEqual([])
      expect(asked).toBe(2)
      expect(notify).toHaveBeenCalledWith(
        expect.objectContaining({ message: expect.stringContaining('ModPack ID: mp-5') })
      )
    } finally {
      vi.useRealTimers()
    }
  })

  it('says the status is unknown, not that the upload failed, once the polls keep failing', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const { modpacks } = await import('@/boot/axios')
      vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-6'))
      vi.mocked(modpacks.get).mockImplementation((url?: string) => url === 'upload/u-6'
        ? Promise.reject(pollFailure())
        : Promise.resolve({ data: url === 'upload/allowance' ? fullAllowance : [] }))
      const wrapper = await mountForm()
      const notify = vi.spyOn(wrapper.vm.$q, 'notify')

      await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
      await flushPromises()
      await vi.advanceTimersByTimeAsync(60000)

      const messages = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
      expect(messages).toEqual([expect.stringContaining('may still be storing it')])
      expect(wrapper.vm.uploading).toBe(false)
    } finally {
      vi.useRealTimers()
    }
  })

  /** Submits an upload that ends stored as upload [uploadId], the first time its status is asked. */
  async function submitStored(uploadId: string) {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted(uploadId))
    vi.mocked(modpacks.get).mockImplementation((url?: string) => url === 'upload/' + uploadId
      ? Promise.resolve(storedStatus(uploadId))
      : Promise.resolve({ data: url === 'upload/allowance' ? fullAllowance : [] }))
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')
    const polls = () => vi.mocked(modpacks.get).mock.calls.filter(([url]) => url === 'upload/' + uploadId)
    return { wrapper, notify, polls }
  }

  /**
   * The upload has ended stored, and reporting it fails: here its own notification throws, standing in for any error in
   * that report. The page has to say so, without calling the upload failed, and free the form; otherwise the error is an
   * unhandled rejection and the form waits for an upload that is long over.
   */
  it('reports a stored upload whose own report fails, and frees the form instead of waiting on it', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const { wrapper, notify, polls } = await submitStored('u-9')
      notify.mockImplementationOnce(() => {
        throw new TypeError('the notification could not be shown')
      })

      await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
      await flushPromises()
      await vi.advanceTimersByTimeAsync(10_000)

      const messages = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
      expect(messages.slice(1), 'the failed report was not told to the user').toEqual(
        [expect.stringContaining('the notification could not be shown')]
      )
      expect(messages.join(' '), 'the stored upload was called failed').not.toContain('Upload failed')
      expect(wrapper.vm.uploading, 'the form still waits for the upload').toBe(false)
      expect(wrapper.vm.scanning).toBe(false)
      expect(wrapper.vm.progress).toBe(0)
      expect(polls(), 'the ended upload was asked about again').toHaveLength(1)
    } finally {
      vi.useRealTimers()
    }
  })

  /**
   * The upload has ended refused, and reporting it fails. The page says it was not accepted and that nothing was stored,
   * rather than sending the user to look for it in the modpack list.
   */
  it('reports a refused upload whose own report fails without sending the user to the modpack list', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-11'))
    vi.mocked(modpacks.get).mockImplementation((url?: string) => Promise.resolve({
      data: url === 'upload/u-11'
        ? {
            uploadId: 'u-11', state: 'REFUSED', answer: {
              message: 'Modpack already exists.', success: false, modPackId: 'mp-1', runConfigId: null, serverPackId: null,
              status: 'ERROR'
            }
          }
        : url === 'upload/allowance' ? fullAllowance : []
    }))
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')
    notify.mockImplementationOnce(() => {
      throw new TypeError('the notification could not be shown')
    })

    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    const messages = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
    expect(messages.slice(1), 'the failed report was not told to the user').toEqual(
      [expect.stringContaining('Nothing was stored')]
    )
    expect(messages.join(' '), 'a refused upload was looked for in the modpack list').not.toContain('modpack list')
    expect(wrapper.vm.uploading, 'the form still waits for the upload').toBe(false)
  })

  /**
   * A status that says stored but carries no answer is reported as not accepted, and so is the failure to report it: the
   * stored-or-not decision is one, made from the answer itself.
   */
  it('reports a stored status without an answer as not accepted, even when that report fails', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted('u-12'))
    vi.mocked(modpacks.get).mockImplementation((url?: string) => Promise.resolve({
      data: url === 'upload/u-12' ? { uploadId: 'u-12', state: 'STORED' } : url === 'upload/allowance' ? fullAllowance : []
    }))
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')
    notify.mockImplementationOnce(() => {
      throw new TypeError('the notification could not be shown')
    })

    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    const messages = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
    expect(messages.slice(1), 'the failed report was told as a stored upload').toEqual(
      [expect.stringContaining('Nothing was stored')]
    )
    expect(wrapper.vm.uploading).toBe(false)
  })

  /**
   * Not even the notification saying so can be shown: the form is freed all the same, and the failure goes to the
   * console, the one place left, instead of becoming an unhandled rejection.
   */
  it('frees the form when no notification can be shown at all', async () => {
    const { wrapper, notify } = await submitStored('u-10')
    notify.mockImplementation(() => {
      throw new TypeError('no notification can be shown')
    })
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => undefined)
    try {
      await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
      await flushPromises()

      expect(wrapper.vm.uploading, 'the form still waits for the upload').toBe(false)
      expect(wrapper.vm.progress).toBe(0)
      expect(consoleError).toHaveBeenCalledWith(
        expect.any(String), expect.any(TypeError), expect.any(TypeError)
      )
    } finally {
      consoleError.mockRestore()
    }
  })

  /** Submits upload [uploadId] and leaves its first status poll pending; resolve it by calling the returned function. */
  async function submitWithPendingPoll(uploadId: string) {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockResolvedValueOnce(accepted(uploadId))
    let answerPoll: (state: string) => void = () => undefined
    vi.mocked(modpacks.get).mockImplementation((url?: string) => url === 'upload/' + uploadId
      ? new Promise(resolve => {
          answerPoll = state => resolve({ data: { uploadId, state, answer: null } })
        })
      : Promise.resolve({ data: url === 'upload/allowance' ? fullAllowance : [] }))
    const wrapper = await mountForm()
    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()
    const polls = () => vi.mocked(modpacks.get).mock.calls.filter(([url]) => url === 'upload/' + uploadId)
    return { wrapper, polls, answerPoll: (state: string) => answerPoll(state) }
  }

  it('stops following an upload when the form is unmounted while a poll is in flight', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const { wrapper, polls, answerPoll } = await submitWithPendingPoll('u-7')
      expect(polls(), 'precondition: the first poll is in flight').toHaveLength(1)

      wrapper.unmount()
      answerPoll('SCANNING')
      await flushPromises()
      await vi.advanceTimersByTimeAsync(9000)

      expect(polls()).toHaveLength(1)
    } finally {
      vi.useRealTimers()
    }
  })

  it('cancels the poll in flight when the form is unmounted', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    try {
      const { wrapper, polls } = await submitWithPendingPoll('u-8')
      const signal = (polls()[0]?.[1] as { signal?: AbortSignal } | undefined)?.signal
      expect(signal, 'the poll was sent without an abort signal').toBeInstanceOf(AbortSignal)

      wrapper.unmount()

      expect(signal?.aborted).toBe(true)
    } finally {
      vi.useRealTimers()
    }
  })

  it('does not report an upload that ended after the form was unmounted', async () => {
    const { wrapper, answerPoll } = await submitWithPendingPoll('u-9')
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')

    wrapper.unmount()
    answerPoll('STORED')
    await flushPromises()

    expect(notify).not.toHaveBeenCalled()
  })

  // --- upload allowance --------------------------------------------------------------------------

  /** The upload button, and the file field's wrapper, whose class says whether QFile is disabled. */
  function uploadControls(wrapper: Awaited<ReturnType<typeof mountForm>>) {
    return {
      button: wrapper.find('button[type="submit"]'),
      field: wrapper.find('.q-file')
    }
  }

  it('asks for the upload allowance when it opens', async () => {
    const { modpacks } = await import('@/boot/axios')

    await mountForm()

    expect(modpacks.get).toHaveBeenCalledWith('upload/allowance')
  })

  it('offers no upload while the allowance is used up', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.get).mockImplementation((url?: string) => Promise.resolve({
      data: url === 'upload/allowance'
        ? { enabled: true, limit: 5, remaining: 0, resetsAt: '2027-03-27T12:30:00Z', retryAfterSeconds: 600 }
        : []
    }))

    const wrapper = await mountForm()

    const { button, field } = uploadControls(wrapper)
    expect(button.attributes('disabled'), 'the upload button is still enabled').toBeDefined()
    expect(field.classes()).toContain('q-field--disabled')
  })

  it('a refusal for the limit takes the upload off offer for the time it names', async () => {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockRejectedValueOnce({
      message: 'Request failed with status code 429',
      response: {
        status: 429,
        data: {
          message: 'Upload limit reached: one address may upload 5 modpacks per hour. Try again in 10 minutes.',
          success: false, modPackId: null, runConfigId: null, serverPackId: null, status: 'ERROR',
          rejection: 'HOURLY_LIMIT', retryAfterSeconds: 600
        }
      }
    })
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')

    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(notify).toHaveBeenCalledWith(expect.objectContaining({
      message: 'Upload failed: Upload limit reached: one address may upload 5 modpacks per hour. Try again in 10 minutes.'
    }))
    expect(uploadAllowanceStore().exhausted).toBe(true)
    expect(uploadControls(wrapper).button.attributes('disabled')).toBeDefined()
  })

  it('asks for the allowance again after an upload that got no response', async () => {
    const { modpacks } = await import('@/boot/axios')
    // Tomcat reads at most 2 MiB of a body it refused early, then closes the connection, and a browser that is still
    // sending then usually never sees the answer: the allowance route is what says whether the limit was the reason.
    vi.mocked(modpacks.postForm).mockRejectedValueOnce(new Error('Network Error'))
    const wrapper = await mountForm()
    vi.mocked(modpacks.get).mockClear()

    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()

    expect(modpacks.get).toHaveBeenCalledWith('upload/allowance')
  })

  // --- the virus scan ----------------------------------------------------------------------------

  /** Submits an upload the server refuses at once with [status] and [data], and returns what the page told the user. */
  async function refusedWith(status: number, data: Record<string, unknown>) {
    const { modpacks } = await import('@/boot/axios')
    vi.mocked(modpacks.postForm).mockRejectedValueOnce({
      message: `Request failed with status code ${status}`,
      response: {
        status,
        data: { success: false, modPackId: null, runConfigId: null, serverPackId: null, status: 'ERROR', ...data }
      }
    })
    const wrapper = await mountForm()
    const notify = vi.spyOn(wrapper.vm.$q, 'notify')
    await wrapper.vm.onSubmit({ target: document.createElement('form') } as unknown as Event)
    await flushPromises()
    const messages = notify.mock.calls.map(([options]) => String((options as { message?: unknown }).message))
    return { wrapper, messages }
  }

  it('a threat that paused the address says so, until when, and takes the upload off offer', async () => {
    const until = '2027-03-28T12:00:00Z'

    const { wrapper, messages } = await endedWith('REFUSED', {
      message: 'The upload was discarded on security grounds.', rejection: 'THREAT', bannedUntil: until
    })

    expect(messages).toContain(
      `The upload was discarded on security grounds. Uploads from this address are paused until ${formatInstant(until)}.`
    )
    expect(uploadAllowanceStore().banned).toBe(true)
    expect(uploadControls(wrapper).button.attributes('disabled')).toBeDefined()
  })

  it('a threat that paused nothing claims no pause', async () => {
    const { messages } = await endedWith('REFUSED', {
      message: 'The upload was discarded on security grounds.', rejection: 'THREAT'
    })

    expect(messages).toContain('The upload was discarded on security grounds.')
    expect(messages.join(' ')).not.toContain('paused')
    expect(uploadAllowanceStore().banned).toBe(false)
  })

  it('an archive the scanner could not check in full is explained and refused without a pause', async () => {
    const { messages } = await endedWith('REFUSED', { message: 'Not scannable.', rejection: 'NOT_SCANNABLE' })

    expect(messages.join(' ')).toContain('could not check this archive in full')
    expect(uploadAllowanceStore().banned).toBe(false)
  })

  it('a scanner that gave no answer accuses nobody', async () => {
    const { messages } = await endedWith('REFUSED', {
      message: 'The virus scanner is not available right now.', rejection: 'SCANNER_UNAVAILABLE', retryAfterSeconds: 60
    })

    const said = messages.join(' ')
    expect(said).toContain('The virus scanner is not available right now')
    expect(said).not.toContain('security')
    expect(uploadAllowanceStore().banned).toBe(false)
  })

  it('a quarantine with no room names no scanner and accuses nobody', async () => {
    const { messages } = await endedWith('REFUSED', {
      message: 'The server has no room for another upload right now.', rejection: 'QUARANTINE_FULL',
      retryAfterSeconds: 60
    })

    const said = messages.join(' ')
    expect(said).toContain('no room for another upload')
    // The shape the sibling scanner test uses to tell its own case from the generic branch.
    expect(said).toContain('Try again in a few minutes.')
    expect(said).not.toContain('virus scanner')
    expect(said).not.toContain('security')
    expect(uploadAllowanceStore().banned).toBe(false)
  })

  it('a paused address is told until when, and offered no upload until then', async () => {
    const until = '2027-03-28T12:00:00Z'

    const { wrapper, messages } = await refusedWith(403, {
      message: 'Uploads from this address are paused.', rejection: 'BANNED', retryAfterSeconds: 3600, bannedUntil: until
    })

    expect(messages.join(' ')).toContain(`Uploads from this address are paused until ${formatInstant(until)}.`)
    expect(uploadAllowanceStore().banned).toBe(true)
    expect(uploadControls(wrapper).button.attributes('disabled')).toBeDefined()
  })

  it('a blacklisted address is told it may not upload, and offered no upload again', async () => {
    const { wrapper, messages } = await refusedWith(403, {
      message: 'Uploads from this address are not accepted.', rejection: 'BLACKLISTED'
    })

    expect(messages).toContain('Uploads from this address are not accepted.')
    expect(messages.join(' ')).not.toContain('paused')
    expect(uploadAllowanceStore().blacklisted).toBe(true)
    expect(uploadControls(wrapper).button.attributes('disabled')).toBeDefined()
  })
})
