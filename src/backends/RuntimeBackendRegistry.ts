export type BackendId = 'llama.cpp' | 'mlc-llm' | 'mnn' | 'localai';
export type ModelAssetFormat = 'gguf' | 'mlc-package' | 'mnn-model' | 'api-model';
export type BackendInstallMode = 'native-adapter-required' | 'external-service';

export type BackendDescriptor = {
  id: BackendId;
  name: string;
  projectUrl: string;
  installMode: BackendInstallMode;
  formats: ModelAssetFormat[];
  accelerators: string[];
  modalities: Array<'text' | 'vision' | 'audio' | 'embeddings' | 'reranking'>;
  offlineCapable: boolean;
  note: string;
};

export const BACKEND_CATALOG: readonly BackendDescriptor[] = [
  {
    id: 'llama.cpp',
    name: 'llama.cpp',
    projectUrl: 'https://github.com/ggml-org/llama.cpp',
    installMode: 'native-adapter-required',
    formats: ['gguf'],
    accelerators: ['CPU', 'Vulkan (when built and detected)', 'OpenCL (when built and detected)'],
    modalities: ['text', 'vision', 'audio', 'embeddings', 'reranking'],
    offlineCapable: true,
    note: 'Target GGUF runtime. A native llama.cpp bridge must be installed and report its backend inventory before this provider is selectable.',
  },
  {
    id: 'mlc-llm',
    name: 'MLC LLM',
    projectUrl: 'https://github.com/mlc-ai/mlc-llm',
    installMode: 'native-adapter-required',
    formats: ['mlc-package'],
    accelerators: ['Android OpenCL (Adreno and Mali, build-dependent)', 'Vulkan on supported desktop targets', 'Metal on Apple targets'],
    modalities: ['text'],
    offlineCapable: true,
    note: 'Requires separately compiled MLC model packages and an Android native adapter; it is not a drop-in GGUF loader.',
  },
  {
    id: 'mnn',
    name: 'MNN / MNN-LLM',
    projectUrl: 'https://github.com/alibaba/MNN',
    installMode: 'native-adapter-required',
    formats: ['mnn-model'],
    accelerators: ['CPU', 'OpenCL/Vulkan/Metal and other build-specific backends'],
    modalities: ['text', 'vision', 'audio', 'embeddings'],
    offlineCapable: true,
    note: 'A separate mobile inference runtime. Model conversion and native libraries are required before it can run in this project.',
  },
  {
    id: 'localai',
    name: 'LocalAI',
    projectUrl: 'https://github.com/mudler/LocalAI',
    installMode: 'external-service',
    formats: ['api-model'],
    accelerators: ['Server-managed CPU/GPU backends'],
    modalities: ['text', 'vision', 'audio', 'embeddings', 'reranking'],
    offlineCapable: false,
    note: 'Optional OpenAI-compatible API connector to a user-configured LocalAI server; it is not embedded in the Android app.',
  },
] as const;

export type BackendSelectionOptions = {
  preferred?: BackendId;
  modelFormat: ModelAssetFormat;
  offlineOnly?: boolean;
  installedAdapters?: readonly BackendId[];
  localAIEndpointConfigured?: boolean;
};

export type BackendSelection = {
  backend: BackendId | null;
  available: boolean;
  reason: string;
  fallbackUsed: boolean;
};

function isBackendReady(
  backend: BackendDescriptor,
  options: BackendSelectionOptions,
): boolean {
  if (backend.installMode === 'native-adapter-required') {
    return options.installedAdapters?.includes(backend.id) === true;
  }
  return options.localAIEndpointConfigured === true && options.offlineOnly !== true;
}

/** Select only an installed backend that accepts the model's actual asset format. */
export function resolveBackendSelection(options: BackendSelectionOptions): BackendSelection {
  const compatible = BACKEND_CATALOG.filter((backend) =>
    backend.formats.includes(options.modelFormat) &&
    (options.offlineOnly !== true || backend.offlineCapable),
  );

  if (options.preferred) {
    const preferred = BACKEND_CATALOG.find((item) => item.id === options.preferred);
    if (!preferred) {
      return { backend: null, available: false, reason: 'Unknown inference backend.', fallbackUsed: false };
    }
    if (!preferred.formats.includes(options.modelFormat)) {
      return {
        backend: null,
        available: false,
        reason: `${preferred.name} does not accept ${options.modelFormat} model assets.`,
        fallbackUsed: false,
      };
    }
    if (options.offlineOnly === true && !preferred.offlineCapable) {
      return {
        backend: null,
        available: false,
        reason: 'Offline-only mode blocks network inference backends.',
        fallbackUsed: false,
      };
    }
    if (!isBackendReady(preferred, options)) {
      return {
        backend: null,
        available: false,
        reason: preferred.installMode === 'native-adapter-required'
          ? `${preferred.name} native adapter and model runtime are not installed.`
          : 'Configure the LocalAI endpoint and verify it with a model-list request first.',
        fallbackUsed: false,
      };
    }
    return { backend: preferred.id, available: true, reason: 'Selected backend is registered as available.', fallbackUsed: false };
  }

  const ready = compatible.find((backend) => isBackendReady(backend, options));
  if (!ready) {
    return {
      backend: null,
      available: false,
      reason: 'No installed backend supports this model asset format.',
      fallbackUsed: false,
    };
  }
  return {
    backend: ready.id,
    available: true,
    reason: 'Selected the first installed compatible backend.',
    fallbackUsed: false,
  };
}

export function getBackendDescriptor(id: BackendId): BackendDescriptor {
  const descriptor = BACKEND_CATALOG.find((item) => item.id === id);
  if (!descriptor) throw new Error(`Unknown backend: ${id}`);
  return descriptor;
}
