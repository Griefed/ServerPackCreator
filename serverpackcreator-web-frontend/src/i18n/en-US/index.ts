// The web UI's strings. en-US is the only locale; src/boot/i18n.ts installs it.

export default {
  reset: {
    countdown: 'Reset in {time}',
    warning: 'Reset in {time}: anything uploaded now will be lost',
    resetting: 'Resetting…'
  },
  upload: {
    remaining: '{remaining} of {limit} uploads left this hour',
    exhausted: 'This address has used up its uploads for this hour. You can upload again in {time}.',
    minutes: '{n} minute | {n} minutes',
    seconds: '{n} second | {n} seconds'
  }
}
