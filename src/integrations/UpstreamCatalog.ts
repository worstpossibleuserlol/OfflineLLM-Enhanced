export type UpstreamIntegration = {
  id: string;
  name: string;
  repository: string;
  license: 'MIT' | 'Apache-2.0';
  focus: string[];
  integrationState: 'core-feature-layer' | 'runtime-adapter-required' | 'optional-api-connector';
};

export const UPSTREAM_PROJECTS: readonly UpstreamIntegration[] = [
  {
    id: 'jegly-offlinellm',
    name: 'OfflineLLM (jegly)',
    repository: 'https://github.com/jegly/OfflineLLM',
    license: 'Apache-2.0',
    focus: ['Android offline-first operation', 'device-aware controls', 'privacy and local security'],
    integrationState: 'core-feature-layer',
  },
  {
    id: 'pocketpal-ai',
    name: 'PocketPal AI',
    repository: 'https://github.com/a-ghorbani/pocketpal-ai',
    license: 'MIT',
    focus: ['assistant profiles', 'model management patterns', 'tool workflows', 'voice and benchmarks'],
    integrationState: 'core-feature-layer',
  },
  {
    id: 'llama-cpp',
    name: 'llama.cpp',
    repository: 'https://github.com/ggml-org/llama.cpp',
    license: 'MIT',
    focus: ['GGUF inference', 'quantized models', 'embeddings', 'multimodal and structured generation'],
    integrationState: 'runtime-adapter-required',
  },
  {
    id: 'mlc-llm',
    name: 'MLC LLM',
    repository: 'https://github.com/mlc-ai/mlc-llm',
    license: 'Apache-2.0',
    focus: ['ML compilation', 'compiled model packages', 'mobile GPU execution'],
    integrationState: 'runtime-adapter-required',
  },
  {
    id: 'mnn',
    name: 'MNN / MNN-LLM',
    repository: 'https://github.com/alibaba/MNN',
    license: 'Apache-2.0',
    focus: ['lightweight mobile inference', 'device backends', 'local multimodal inference'],
    integrationState: 'runtime-adapter-required',
  },
  {
    id: 'localai',
    name: 'LocalAI',
    repository: 'https://github.com/mudler/LocalAI',
    license: 'MIT',
    focus: ['OpenAI-compatible endpoints', 'tools and agents', 'embeddings and reranking'],
    integrationState: 'optional-api-connector',
  },
] as const;
