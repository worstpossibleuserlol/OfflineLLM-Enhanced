const test = require('node:test');
const assert = require('node:assert/strict');

const {
  UPSTREAM_PROJECTS,
} = require('../.test-build/integrations/UpstreamCatalog.js');
const {
  resolveBackendSelection,
} = require('../.test-build/backends/RuntimeBackendRegistry.js');
const {
  validateLocalAIBaseUrl,
} = require('../.test-build/backends/LocalAIClient.js');
const {
  createAssistantProfile,
  applyAssistantProfile,
  AssistantProfileStore,
} = require('../.test-build/assistants/AssistantProfiles.js');
const {
  SafeToolRegistry,
} = require('../.test-build/tools/SafeToolRegistry.js');
const {
  chunkDocumentText,
  KnowledgeBaseStore,
  formatKnowledgeContext,
} = require('../.test-build/retrieval/KnowledgeBase.js');
const {
  summarizeBenchmarkHistory,
} = require('../.test-build/benchmark/BenchmarkAnalytics.js');
const { rankDocumentsHybrid } = require('../.test-build/retrieval/VectorSearch.js');
const {
  detectGpuFamily,
  buildDeviceOptimizationPlan,
} = require('../.test-build/device/DeviceOptimizer.js');
const {
  summarizeGGUFMetadata,
  estimateKvCacheBytes,
  assessModelFit,
} = require('../.test-build/models/GGUFCompatibility.js');

test('the upstream catalog contains the six selected projects', () => {
  assert.equal(UPSTREAM_PROJECTS.length, 6);
  assert.ok(UPSTREAM_PROJECTS.some((source) => source.id === 'pocketpal-ai'));
  assert.ok(UPSTREAM_PROJECTS.some((source) => source.id === 'jegly-offlinellm'));
});

test('no backend is reported available until an adapter or LocalAI endpoint is configured', () => {
  const noAdapter = resolveBackendSelection({ modelFormat: 'gguf', offlineOnly: true });
  assert.equal(noAdapter.available, false);
  const llama = resolveBackendSelection({
    modelFormat: 'gguf',
    offlineOnly: true,
    installedAdapters: ['llama.cpp'],
  });
  assert.equal(llama.backend, 'llama.cpp');
  assert.equal(llama.available, true);
});

test('backend selection rejects format mismatches and uninstalled MLC/MNN adapters', () => {
  const mismatch = resolveBackendSelection({
    preferred: 'llama.cpp',
    modelFormat: 'mlc-package',
    installedAdapters: ['llama.cpp'],
  });
  assert.equal(mismatch.available, false);
  assert.match(mismatch.reason, /does not accept/i);

  const mlc = resolveBackendSelection({
    preferred: 'mlc-llm',
    modelFormat: 'mlc-package',
    offlineOnly: true,
  });
  assert.equal(mlc.available, false);
  assert.match(mlc.reason, /native adapter/i);

  const mnn = resolveBackendSelection({
    preferred: 'mnn',
    modelFormat: 'mnn-model',
    installedAdapters: ['mnn'],
    offlineOnly: true,
  });
  assert.equal(mnn.backend, 'mnn');
  assert.equal(mnn.available, true);
});

test('LocalAI is private-network by default and public access requires HTTPS opt-in', () => {
  assert.equal(
    validateLocalAIBaseUrl('http://192.168.1.20:8080/v1'),
    'http://192.168.1.20:8080/v1',
  );
  assert.throws(() => validateLocalAIBaseUrl('http://example.com:8080/v1'), /private LAN/i);
  assert.throws(() => validateLocalAIBaseUrl('https://example.com/v1'), /blocked by default/i);
  assert.equal(
    validateLocalAIBaseUrl('https://example.com/v1', { allowRemoteHttps: true }),
    'https://example.com/v1',
  );
});

test('assistant profiles validate settings and replace previous system messages', () => {
  const profile = createAssistantProfile({
    name: 'Code helper',
    description: 'Local coding assistant',
    systemPrompt: 'Be precise and explain assumptions.',
    modelUri: null,
    allowedToolIds: ['calculator'],
    generation: { temperature: 0.2, topP: 0.9, maxTokens: 700 },
  });
  const messages = applyAssistantProfile(profile, [
    { role: 'system', content: 'old system prompt' },
    { role: 'user', content: 'hello' },
  ]);
  assert.equal(messages.length, 2);
  assert.equal(messages[0].content, 'Be precise and explain assumptions.');
  assert.equal(messages[1].content, 'hello');
  assert.throws(() => createAssistantProfile({
    name: 'Bad',
    description: '',
    systemPrompt: 'x',
    modelUri: null,
    allowedToolIds: [],
    generation: { temperature: 3, topP: 0.9, maxTokens: 64 },
  }), /system prompt|generation settings/i);
});

test('assistant profiles persist through an injected storage adapter', async () => {
  const values = new Map();
  const storage = {
    getItem: async (key) => values.get(key) ?? null,
    setItem: async (key, value) => { values.set(key, value); },
  };
  const store = new AssistantProfileStore(storage);
  const profile = createAssistantProfile({
    name: 'Research',
    description: 'Document helper',
    systemPrompt: 'Use cited local sources.',
    modelUri: null,
    allowedToolIds: [],
    generation: { temperature: 0.4, topP: 0.95, maxTokens: 512 },
  });
  await store.save(profile);
  assert.equal((await store.list()).length, 1);
  assert.equal(await store.remove(profile.id), true);
  assert.equal((await store.list()).length, 0);
});

test('tool execution is allow-listed, schema-checked, and approval-gated', async () => {
  const tools = new SafeToolRegistry();
  tools.register({
    name: 'add_numbers',
    description: 'Add two numbers.',
    parameters: {
      type: 'object',
      properties: {
        a: { type: 'number', minimum: 0 },
        b: { type: 'number', minimum: 0 },
      },
      required: ['a', 'b'],
      additionalProperties: false,
    },
  }, ({ a, b }) => a + b);

  const call = { name: 'add_numbers', arguments: { a: 2, b: 3 } };
  await assert.rejects(() => tools.execute(call), /approval/i);
  assert.equal(await tools.execute(call, true), 5);
  assert.throws(() => tools.validate({
    name: 'add_numbers',
    arguments: { a: 2, b: 3, command: 'unexpected' },
  }), /additional properties/i);
  assert.throws(() => tools.validate({ name: 'not_registered', arguments: {} }), /not allow-listed/i);
});

test('RAG chunks, embeds, persists, retrieves, and labels local sources', async () => {
  const sourceText = 'Mali Vulkan backend provides GPU acceleration. '.repeat(30);
  const chunks = chunkDocumentText('doc-1', 'GPU notes', sourceText, {
    chunkChars: 400,
    overlapChars: 40,
  });
  assert.ok(chunks.length > 1);
  assert.ok(chunks.every((chunk) => chunk.text.length <= 400));

  const values = new Map();
  const storage = {
    getItem: async (key) => values.get(key) ?? null,
    setItem: async (key, value) => { values.set(key, value); },
  };
  const embed = async (text) => [
    /mali/i.test(text) ? 1 : 0,
    /adreno/i.test(text) ? 1 : 0,
  ];
  const knowledge = new KnowledgeBaseStore(storage, embed, 'test-embedding-model');
  const indexedCount = await knowledge.addDocument({
    id: 'doc-1',
    title: 'GPU notes',
    text: sourceText,
  }, { chunkChars: 400, overlapChars: 40 });
  assert.ok(indexedCount > 1);
  const results = await knowledge.search('Mali GPU acceleration', 3);
  assert.ok(results.length > 0);
  assert.ok(results[0].score > 0);
  const context = formatKnowledgeContext(results, 4000);
  assert.match(context.context, /untrusted reference material/i);
  assert.equal(context.sources[0].title, 'GPU notes');
  assert.equal(await knowledge.removeDocument('doc-1'), indexedCount);
});

test('RAG prevents mixing embedding spaces', async () => {
  const values = new Map();
  const storage = {
    getItem: async (key) => values.get(key) ?? null,
    setItem: async (key, value) => { values.set(key, value); },
  };
  const embed = async () => [1, 0];
  const first = new KnowledgeBaseStore(storage, embed, 'embedder-a');
  await first.addDocument({ id: 'a', title: 'A', text: 'A short local document.' }, { chunkChars: 200 });
  const second = new KnowledgeBaseStore(storage, embed, 'embedder-b');
  await assert.rejects(
    () => second.search('question'),
    /does not match/i,
  );
});

test('Mali and Adreno require matching runtime-reported GPU backends', () => {
  assert.equal(detectGpuFamily('Mali-G610 MC2'), 'mali');
  assert.equal(detectGpuFamily('Qualcomm Adreno 740'), 'adreno');

  const maliPlan = buildDeviceOptimizationPlan({
    gpuName: 'Mali-G610 MC2',
    availableMemoryMB: 5000,
    cpuCores: 8,
    availableAccelerators: [{ kind: 'vulkan', deviceName: 'Mali-G610' }],
  }, { mode: 'balanced', enableGpuOffload: true, requestedGpuLayers: 99, memoryReserveMB: 768, autoBatteryMode: true });
  assert.equal(maliPlan.accelerator, 'vulkan');
  assert.equal(maliPlan.gpuOffloadEnabled, true);
  assert.equal(maliPlan.gpuLayers, 8);

  const unreported = buildDeviceOptimizationPlan({
    gpuName: 'Mali-G610 MC2',
    availableMemoryMB: 5000,
    availableAccelerators: [],
  }, { mode: 'balanced', enableGpuOffload: true, requestedGpuLayers: 8, memoryReserveMB: 768, autoBatteryMode: true });
  assert.equal(unreported.accelerator, 'cpu');
  assert.equal(unreported.gpuOffloadEnabled, false);
});

test('thermal and unknown-memory safety disable GPU offload', () => {
  const unknownMemory = buildDeviceOptimizationPlan({
    gpuName: 'Adreno 740',
    availableAccelerators: [{ kind: 'opencl', deviceName: 'Adreno 740' }],
  }, { mode: 'performance', enableGpuOffload: true, requestedGpuLayers: 8, memoryReserveMB: 768, autoBatteryMode: true });
  assert.equal(unknownMemory.gpuOffloadEnabled, false);

  const hot = buildDeviceOptimizationPlan({
    gpuName: 'Adreno 740',
    availableMemoryMB: 6000,
    thermalLevel: 5,
    availableAccelerators: [{ kind: 'opencl', deviceName: 'Adreno 740' }],
  }, { mode: 'performance', enableGpuOffload: true, requestedGpuLayers: 8, memoryReserveMB: 768, autoBatteryMode: true });
  assert.equal(hot.gpuOffloadEnabled, false);
  assert.equal(hot.canStart, false);
});

test('GGUF metadata and KV cache estimate use architecture facts', () => {
  const summary = summarizeGGUFMetadata({
    'general.architecture': 'llama',
    'general.name': 'Qwen local',
    'general.parameter_count': 1_000_000_000,
    'llama.context_length': 32768,
    'llama.block_count': 24,
    'llama.embedding_length': 2048,
    'llama.attention.head_count': 16,
    'llama.attention.head_count_kv': 4,
  });
  assert.equal(summary.architecture, 'llama');
  assert.equal(summary.parameterCount, 1_000_000_000);
  const cacheBytes = estimateKvCacheBytes({
    contextTokens: 2048,
    blockCount: summary.blockCount,
    embeddingLength: summary.embeddingLength,
    attentionHeadCount: summary.attentionHeadCount,
    attentionHeadCountKv: summary.attentionHeadCountKv,
  });
  assert.ok(cacheBytes > 0);
  const fit = assessModelFit({
    modelFileBytes: 1_000_000_000,
    availableMemoryBytes: 4_000_000_000,
    reserveMemoryBytes: 700_000_000,
    kvCacheBytes: cacheBytes,
  });
  assert.equal(typeof fit.fits, 'boolean');
});

test('benchmark history reports measured medians by model, device, backend', () => {
  const records = summarizeBenchmarkHistory([
    { id: '1', modelKey: 'qwen-1b', deviceKey: 'mali-device', backend: 'CPU', createdAt: '2026-01-01T00:00:00Z', promptTokensPerSecond: 10, generationTokensPerSecond: 20 },
    { id: '2', modelKey: 'qwen-1b', deviceKey: 'mali-device', backend: 'CPU', createdAt: '2026-01-02T00:00:00Z', promptTokensPerSecond: 20, generationTokensPerSecond: 40 },
    { id: '3', modelKey: 'qwen-1b', deviceKey: 'mali-device', backend: 'CPU', createdAt: '2026-01-03T00:00:00Z', promptTokensPerSecond: 30, generationTokensPerSecond: 60 },
    { id: 'bad', modelKey: 'qwen-1b', deviceKey: 'mali-device', backend: 'CPU', createdAt: 'bad-date', promptTokensPerSecond: 999, generationTokensPerSecond: 999 },
  ]);
  assert.equal(records.length, 1);
  assert.equal(records[0].sampleCount, 3);
  assert.equal(records[0].medianPromptTokensPerSecond, 20);
  assert.equal(records[0].medianGenerationTokensPerSecond, 40);
});


test('hybrid RAG combines semantic similarity with lexical BM25 ranking', () => {
  const results = rankDocumentsHybrid('Mali thermal throttling', [1, 0], [
    { id: 'semantic', text: 'GPU device performance under load.', embedding: [1, 0] },
    { id: 'lexical', text: 'Mali thermal throttling and device temperature.', embedding: [0.2, 0.98] },
    { id: 'unrelated', text: 'A recipe for vegetable soup.', embedding: [-1, 0] },
  ], 3);
  assert.equal(results[0].id, 'lexical');
  assert.ok(results[0].lexicalScore > results[0].semanticScore);
  assert.ok(results.every((item) => item.score >= 0 && item.score <= 1));
});

test('hybrid retrieval validates query, weights, and BM25 parameters', () => {
  const documents = [{ id: 'one', text: 'local model', embedding: [1, 0] }];
  assert.throws(() => rankDocumentsHybrid('', [1, 0], documents), /query/i);
  assert.throws(() => rankDocumentsHybrid('model', [1, 0], documents, 5, {
    semanticWeight: 0, lexicalWeight: 0,
  }), /weights/i);
  assert.throws(() => rankDocumentsHybrid('model', [1, 0], documents, 5, { b: 2 }), /parameters/i);
});


test('tool arguments validate nested JSON Schema 2020-12 constraints', async () => {
  const tools = new SafeToolRegistry();
  tools.register({
    name: 'create_event',
    description: 'Create a validated calendar event.',
    parameters: {
      $schema: 'https://json-schema.org/draft/2020-12/schema',
      type: 'object',
      properties: {
        title: { type: 'string', minLength: 3, maxLength: 80, pattern: '^[A-Z]' },
        email: { type: 'string', format: 'email' },
        attendees: {
          type: 'array',
          minItems: 1,
          uniqueItems: true,
          items: {
            type: 'object',
            properties: {
              name: { type: 'string', minLength: 1 },
              role: { type: 'string', enum: ['host', 'guest'] },
              seats: { type: 'integer', minimum: 1, maximum: 12 },
            },
            required: ['name', 'role', 'seats'],
            additionalProperties: false,
          },
        },
        timezone: { '$ref': '#/$defs/timezone' },
      },
      required: ['title', 'email', 'attendees', 'timezone'],
      additionalProperties: false,
      $defs: {
        timezone: { type: 'string', enum: ['Asia/Jakarta', 'UTC'] },
      },
    },
  }, async (args) => args);

  const good = {
    title: 'Project sync',
    email: 'team@example.com',
    attendees: [{ name: 'Alex', role: 'host', seats: 2 }],
    timezone: 'Asia/Jakarta',
  };
  const validated = tools.validate({ name: 'create_event', arguments: good });
  assert.equal(validated.arguments.title, 'Project sync');
  await assert.rejects(() => tools.execute({
    name: 'create_event',
    arguments: good,
  }), /approval/i);
  assert.deepEqual(await tools.execute({
    name: 'create_event',
    arguments: good,
  }, true), good);

  assert.throws(() => tools.validate({
    name: 'create_event',
    arguments: { ...good, attendees: [{ name: '', role: 'admin', seats: 0 }] },
  }), /JSON Schema/i);
  assert.throws(() => tools.validate({
    name: 'create_event',
    arguments: { ...good, email: 'not-an-email' },
  }), /JSON Schema/i);
  assert.throws(() => tools.validate({
    name: 'create_event',
    arguments: { ...good, extra: true },
  }), /JSON Schema/i);
});

test('tool JSON Schema rejects remote references and malformed definitions', () => {
  const tools = new SafeToolRegistry();
  assert.throws(() => tools.register({
    name: 'remote_ref',
    description: 'Must not load remote schemas.',
    parameters: {
      type: 'object',
      properties: { value: { '$ref': 'https://example.com/schema.json' } },
    },
  }, () => null), /local/i);
  assert.throws(() => tools.register({
    name: 'bad_schema',
    description: 'Invalid schema.',
    parameters: { type: 'object', properties: { count: { type: 'made-up' } } },
  }, () => null), /invalid|compile/i);
});
