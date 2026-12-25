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
    seconds: '{n} second | {n} seconds',
    banned: 'Uploads from this address are paused until {time}.',
    blacklisted: 'Uploads from this address are not accepted.',
    threat: 'The upload was discarded on security grounds.',
    threatBanned: 'The upload was discarded on security grounds. Uploads from this address are paused until {time}.',
    notScannable: 'The virus scanner could not check this archive in full, because it is too large, too deeply nested ' +
      'or encrypted, so it was not accepted.',
    scannerUnavailable: 'The virus scanner is not available right now, so the upload was not accepted. ' +
      'Try again in a few minutes.',
    quarantineFull: 'The server has no room for another upload right now, so the upload was not accepted. ' +
      'Try again in a few minutes.',
    scanning: 'The upload arrived and is being checked for viruses. This can take a few minutes; this page says so ' +
      'when it is done.',
    lost: 'The server no longer knows this upload, perhaps because it restarted. Please upload it again.',
    statusUnknown: 'The upload arrived, but this page lost track of it, and the server may still be storing it. ' +
      'Check the modpack list before you upload it again.',
    unreported: 'The upload has ended, but this page could not show its result ({reason}). ' +
      'Check the modpack list before you upload it again.',
    unreportedRefused: 'The upload was not accepted, but this page could not show why ({reason}). Nothing was stored.'
  }
}
