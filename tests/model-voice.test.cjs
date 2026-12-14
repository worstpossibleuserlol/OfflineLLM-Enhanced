const test = require('node:test');
const assert = require('node:assert/strict');

const { ModelLibrary } = require('../.test-build/models/ModelLibrary.js');
const { VoiceRuntimeRegistry } = require('../.test-build/voice/VoiceRuntimeRegistry.js');

function fakeStorage() {
  const map = new Map();
  return {
    map,
    getItem: async (key) => map.get(key) ?? null,
    setItem: async (key, value) => { map.set(key, value); },
  };
}

test('model library imports app-private assets, stores hashes, and verifies integrity', async () => {
  const storage = fakeStorage();
  const files = {
    isAppPrivate: async () => true,
    stat: async () => ({ sizeBytes: 2048 }),
    sha256: async () => 'a'.repeat(64),
    remove: async () => {},
  };
  const library = new ModelLibrary(storage, files);
  const model = await library.registerImportedModel({
    name: 'Tiny GGUF',
    uri: 'file:///app/models/tiny.gguf',
    format: 'gguf',
    metadata: { architecture: 'llama', parameters: 1000000000 },
  });
  assert.equal(model.sizeBytes, 2048);
  assert.equal(model.sha256, 'a'.repeat(64));
  assert.equal((await library.list()).length, 1);
  assert.equal(await library.verifyIntegrity(model.id), true);
});

test('model library blocks network paths, external storage and invalid model extensions', async () => {
  const privateLibrary = new ModelLibrary(fakeStorage(), {
    isAppPrivate: async () => true,
    stat: async () => ({ sizeBytes: 1 }),
  });
  await assert.rejects(() => privateLibrary.registerImportedModel({
    name: 'Remote',
    uri: 'https://example.com/model.gguf',
    format: 'gguf',
  }), /local file/i);
  await assert.rejects(() => privateLibrary.registerImportedModel({
    name: 'Wrong extension',
    uri: 'file:///app/models/model.bin',
    format: 'gguf',
  }), /\.gguf/i);
  const externalLibrary = new ModelLibrary(fakeStorage(), {
    isAppPrivate: async () => false,
    stat: async () => ({ sizeBytes: 1 }),
  });
  await assert.rejects(() => externalLibrary.registerImportedModel({
    name: 'External',
    uri: 'file:///sdcard/Download/model.gguf',
    format: 'gguf',
  }), /app-private/i);
});

test('model removal keeps files unless deletion was explicitly requested', async () => {
  const storage = fakeStorage();
  let removed = 0;
  const library = new ModelLibrary(storage, {
    isAppPrivate: async () => true,
    stat: async () => ({ sizeBytes: 128 }),
    remove: async () => { removed += 1; },
  });
  const model = await library.registerImportedModel({
    name: 'Model',
    uri: 'file:///app/models/model.gguf',
    format: 'gguf',
  });
  await library.remove(model.id);
  assert.equal(removed, 0);
  const reimported = await library.registerImportedModel({
    name: 'Model',
    uri: 'file:///app/models/model.gguf',
    format: 'gguf',
  });
  await library.remove(reimported.id, { deleteFile: true });
  assert.equal(removed, 1);
});

test('voice registry respects offline policy, capability and memory requirements', async () => {
  const registry = new VoiceRuntimeRegistry();
  registry.register({
    descriptor: {
      id: 'offline-asr',
      name: 'Offline ASR',
      capability: 'speech-to-text',
      offline: true,
      supportedLocales: ['en-US', 'id-ID'],
      minimumMemoryMB: 512,
    },
    isAvailable: async () => true,
    transcribe: async () => ({ text: 'hello', durationMs: 1000 }),
  });
  registry.register({
    descriptor: {
      id: 'cloud-tts',
      name: 'Cloud TTS',
      capability: 'text-to-speech',
      offline: false,
      supportedLocales: ['en-US'],
      minimumMemoryMB: 0,
    },
    isAvailable: async () => true,
    synthesize: async () => ({ audioUri: 'file:///app/audio/out.wav', durationMs: 900 }),
  });
  assert.equal((await registry.available('speech-to-text', {
    offlineOnly: true,
    availableMemoryMB: 1024,
  })).length, 1);
  assert.equal((await registry.available('text-to-speech', {
    offlineOnly: true,
    availableMemoryMB: 1024,
  })).length, 0);
  assert.equal((await registry.available('speech-to-text', {
    offlineOnly: true,
    availableMemoryMB: 128,
  })).length, 0);
  assert.equal((await registry.transcribe('offline-asr', 'file:///app/audio/in.wav', {
    offlineOnly: true,
    availableMemoryMB: 1024,
  })).text, 'hello');
  await assert.rejects(() => registry.synthesize('cloud-tts', 'hello', {
    offlineOnly: true,
    availableMemoryMB: 1024,
  }), /offline-only/i);
  await assert.rejects(() => registry.transcribe('offline-asr', 'https://example.com/input.wav', {
    offlineOnly: true,
    availableMemoryMB: 1024,
  }), /local file/i);
});
