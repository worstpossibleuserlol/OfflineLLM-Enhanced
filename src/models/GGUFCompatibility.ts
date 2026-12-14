export type GGUFScalar = string | number | boolean;
export type GGUFMetadata = Record<string, unknown>;

export type GGUFModelSummary = {
  name: string;
  architecture: string;
  parameterCount: number | null;
  quantization: string | null;
  fileType: string | null;
  contextLength: number | null;
  blockCount: number | null;
  embeddingLength: number | null;
  attentionHeadCount: number | null;
  attentionHeadCountKv: number | null;
};

export type ModelFitAssessment = {
  estimatedKvCacheBytes: number | null;
  estimatedRequiredBytes: number | null;
  availableAfterReserveBytes: number;
  fits: boolean | null;
  reason: string;
};

function positiveInteger(value: unknown): number | null {
  return typeof value === 'number' && Number.isSafeInteger(value) && value > 0
    ? value
    : null;
}

function scalarString(value: unknown): string | null {
  return typeof value === 'string' && value.trim() ? value.trim() : null;
}

export function summarizeGGUFMetadata(metadata: GGUFMetadata): GGUFModelSummary {
  const architecture = scalarString(metadata['general.architecture']);
  if (!architecture) throw new Error('GGUF metadata is missing general.architecture.');

  const prefix = architecture + '.';
  const fileType = metadata['general.file_type'];
  const parameterCount = positiveInteger(metadata['general.parameter_count']);
  const contextLength = positiveInteger(metadata[prefix + 'context_length']);
  const blockCount = positiveInteger(metadata[prefix + 'block_count']);
  const embeddingLength = positiveInteger(metadata[prefix + 'embedding_length']);
  const attentionHeadCount = positiveInteger(metadata[prefix + 'attention.head_count']);
  const attentionHeadCountKv = positiveInteger(metadata[prefix + 'attention.head_count_kv']);
  const quantization = scalarString(metadata['general.quantization_version']) ??
    scalarString(metadata['quantization']);
  return {
    name: scalarString(metadata['general.name']) ?? 'Unnamed GGUF model',
    architecture,
    parameterCount,
    quantization,
    fileType: typeof fileType === 'string' || typeof fileType === 'number'
      ? String(fileType)
      : null,
    contextLength,
    blockCount,
    embeddingLength,
    attentionHeadCount,
    attentionHeadCountKv,
  };
}

/**
 * Estimates the K/V cache from GGUF architecture metadata. The estimate is
 * intentionally unavailable when required architecture values are missing.
 */
export function estimateKvCacheBytes(input: {
  contextTokens: number;
  blockCount: number | null;
  embeddingLength: number | null;
  attentionHeadCount: number | null;
  attentionHeadCountKv: number | null;
  bytesPerElement?: number;
}): number | null {
  const { contextTokens, blockCount, embeddingLength, attentionHeadCount } = input;
  const kvHeads = input.attentionHeadCountKv ?? attentionHeadCount;
  const bytesPerElement = input.bytesPerElement ?? 2;
  if (!Number.isInteger(contextTokens) || contextTokens < 1 ||
      !blockCount || !embeddingLength || !attentionHeadCount || !kvHeads ||
      !Number.isFinite(bytesPerElement) || bytesPerElement <= 0 ||
      kvHeads > attentionHeadCount || embeddingLength % attentionHeadCount !== 0) {
    return null;
  }
  const headDimension = embeddingLength / attentionHeadCount;
  const bytes = 2 * contextTokens * blockCount * kvHeads * headDimension * bytesPerElement;
  return Number.isSafeInteger(bytes) && bytes > 0 ? bytes : null;
}

export function assessModelFit(input: {
  modelFileBytes: number;
  availableMemoryBytes: number;
  reserveMemoryBytes: number;
  kvCacheBytes: number | null;
  runtimeOverheadRatio?: number;
}): ModelFitAssessment {
  const { modelFileBytes, availableMemoryBytes, reserveMemoryBytes, kvCacheBytes } = input;
  if (![modelFileBytes, availableMemoryBytes, reserveMemoryBytes].every(Number.isFinite) ||
      modelFileBytes <= 0 || availableMemoryBytes < 0 || reserveMemoryBytes < 0 ||
      kvCacheBytes !== null && (!Number.isFinite(kvCacheBytes) || kvCacheBytes < 0)) {
    throw new Error('Model fit inputs must be finite, non-negative memory values.');
  }
  const availableAfterReserveBytes = Math.max(0, availableMemoryBytes - reserveMemoryBytes);
  if (kvCacheBytes === null) {
    return {
      estimatedKvCacheBytes: null,
      estimatedRequiredBytes: null,
      availableAfterReserveBytes,
      fits: null,
      reason: 'GGUF metadata is incomplete; a safe context-memory estimate is unavailable.',
    };
  }
  const overheadRatio = input.runtimeOverheadRatio ?? 0.15;
  if (!Number.isFinite(overheadRatio) || overheadRatio < 0 || overheadRatio > 1) {
    throw new Error('Runtime overhead ratio must be between 0 and 1.');
  }
  const rawRequired = modelFileBytes + kvCacheBytes;
  const estimatedRequiredBytes = Math.ceil(rawRequired * (1 + overheadRatio));
  const fits = estimatedRequiredBytes <= availableAfterReserveBytes;
  return {
    estimatedKvCacheBytes: kvCacheBytes,
    estimatedRequiredBytes,
    availableAfterReserveBytes,
    fits,
    reason: fits
      ? 'Estimated model and KV-cache memory fit within available memory after the reserve.'
      : 'Estimated memory exceeds the safe available budget; reduce context or choose a smaller quantization.',
  };
}
