import type { KeyValueStorage } from '../assistants/AssistantProfiles';

export const MODEL_LIBRARY_STORAGE_KEY = '@offlinellm/model-library/v1';
export const MAX_LIBRARY_MODELS = 200;

export type ManagedModelFormat = 'gguf' | 'mlc-package' | 'mnn-model';
export type ManagedModelRecord = {
  id: string;
  name: string;
  uri: string;
  format: ManagedModelFormat;
  sizeBytes: number;
  sha256: string | null;
  addedAt: string;
  metadata: Record<string, string | number | boolean>;
};

export type ImportedModelInput = {
  id?: string;
  name: string;
  uri: string;
  format: ManagedModelFormat;
  metadata?: Record<string, string | number | boolean>;
};

export type ModelFilePort = {
  /** Must resolve true only for the app's own private files directory. */
  isAppPrivate(uri: string): Promise<boolean>;
  stat(uri: string): Promise<{ sizeBytes: number }>;
  sha256?(uri: string): Promise<string>;
  remove?(uri: string): Promise<void>;
};

export type ModelRemovalOptions = { deleteFile?: boolean };

function makeId(): string {
  return 'model-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10);
}

function assertFileUri(uri: string): string {
  const value = uri.trim();
  if (!value.startsWith('file://') || value.length > 4096 || value.includes('\0')) {
    throw new Error('Model assets must use a local file:// URI.');
  }
  return value;
}

function assertFormatExtension(uri: string, format: ManagedModelFormat): void {
  const path = uri.split('?')[0].split('#')[0].toLowerCase();
  if (format === 'gguf' && !path.endsWith('.gguf')) {
    throw new Error('GGUF assets must use the .gguf extension.');
  }
  if (format === 'mlc-package' && !/(\.json|\.so|\.tar|\.bin)$/.test(path)) {
    throw new Error('MLC package assets must use a recognized package/model file extension.');
  }
  if (format === 'mnn-model' && !/(\.mnn|\.json|\.bin)$/.test(path)) {
    throw new Error('MNN assets must use a recognized .mnn/model file extension.');
  }
}

function normalizeMetadata(
  metadata: Record<string, unknown>,
): Record<string, string | number | boolean> {
  const output: Record<string, string | number | boolean> = {};
  const entries = Object.entries(metadata);
  if (entries.length > 128) throw new Error('Model metadata contains too many fields.');
  for (const [key, value] of entries) {
    if (!key.trim() || key.length > 160 ||
        !(typeof value === 'string' && value.length <= 4096 ||
          typeof value === 'number' && Number.isFinite(value) ||
          typeof value === 'boolean')) {
      throw new Error('Model metadata contains an unsupported key or value.');
    }
    output[key] = value;
  }
  return output;
}

function normalizeRecord(value: unknown): ManagedModelRecord {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    throw new Error('Model library entry is invalid.');
  }
  const item = value as Record<string, unknown>;
  if (typeof item.id !== 'string' || !item.id.trim() || item.id.length > 160 ||
      typeof item.name !== 'string' || !item.name.trim() || item.name.length > 255 ||
      typeof item.uri !== 'string' ||
      !['gguf', 'mlc-package', 'mnn-model'].includes(String(item.format)) ||
      typeof item.sizeBytes !== 'number' || !Number.isSafeInteger(item.sizeBytes) || item.sizeBytes <= 0 ||
      typeof item.addedAt !== 'string' || !Number.isFinite(Date.parse(item.addedAt)) ||
      !(item.sha256 === null || typeof item.sha256 === 'string' && /^[a-f0-9]{64}$/.test(item.sha256)) ||
      typeof item.metadata !== 'object' || item.metadata === null || Array.isArray(item.metadata)) {
    throw new Error('Model library entry has invalid fields.');
  }
  const uri = assertFileUri(item.uri);
  assertFormatExtension(uri, item.format as ManagedModelFormat);
  return {
    id: item.id,
    name: item.name,
    uri,
    format: item.format as ManagedModelFormat,
    sizeBytes: item.sizeBytes,
    sha256: item.sha256 as string | null,
    addedAt: item.addedAt,
    metadata: normalizeMetadata(item.metadata as Record<string, unknown>),
  };
}

export class ModelLibrary {
  constructor(
    private readonly storage: KeyValueStorage,
    private readonly files: ModelFilePort,
    private readonly key = MODEL_LIBRARY_STORAGE_KEY,
  ) {}

  async list(): Promise<ManagedModelRecord[]> {
    const raw = await this.storage.getItem(this.key);
    if (!raw) return [];
    let parsed: unknown;
    try { parsed = JSON.parse(raw); }
    catch { throw new Error('Model library data is corrupt; the original data was left untouched.'); }
    if (!Array.isArray(parsed) || parsed.length > MAX_LIBRARY_MODELS) {
      throw new Error('Model library data is invalid; the original data was left untouched.');
    }
    const records = parsed.map(normalizeRecord);
    const ids = new Set<string>();
    const uris = new Set<string>();
    for (const record of records) {
      if (ids.has(record.id) || uris.has(record.uri)) {
        throw new Error('Model library contains duplicate ids or file paths; original data was left untouched.');
      }
      ids.add(record.id);
      uris.add(record.uri);
    }
    return records;
  }

  async registerImportedModel(input: ImportedModelInput): Promise<ManagedModelRecord> {
    const uri = assertFileUri(input.uri);
    assertFormatExtension(uri, input.format);
    if (!await this.files.isAppPrivate(uri)) {
      throw new Error('Model asset is not inside app-private storage.');
    }
    const name = input.name.trim();
    if (!name || name.length > 255) throw new Error('Model name must contain 1 to 255 characters.');
    const stat = await this.files.stat(uri);
    if (!Number.isSafeInteger(stat.sizeBytes) || stat.sizeBytes <= 0) {
      throw new Error('Selected model asset is missing, empty, or has an invalid file size.');
    }
    const existing = await this.list();
    if (existing.some((record) => record.uri === uri)) {
      throw new Error('This model file is already registered.');
    }
    if (existing.length >= MAX_LIBRARY_MODELS) {
      throw new Error('The model library is limited to ' + MAX_LIBRARY_MODELS + ' assets.');
    }

    let sha256: string | null = null;
    if (this.files.sha256) {
      const digest = (await this.files.sha256(uri)).toLowerCase();
      if (!/^[a-f0-9]{64}$/.test(digest)) throw new Error('Model file hashing returned an invalid SHA-256 digest.');
      sha256 = digest;
    }

    const record: ManagedModelRecord = normalizeRecord({
      id: input.id ?? makeId(),
      name,
      uri,
      format: input.format,
      sizeBytes: stat.sizeBytes,
      sha256,
      addedAt: new Date().toISOString(),
      metadata: normalizeMetadata(input.metadata ?? {}),
    });
    await this.storage.setItem(this.key, JSON.stringify([record, ...existing]));
    return record;
  }

  async verifyIntegrity(modelId: string): Promise<boolean> {
    const records = await this.list();
    const target = records.find((record) => record.id === modelId);
    if (!target) throw new Error('Model was not found in the library.');
    if (!target.sha256 || !this.files.sha256) {
      throw new Error('A saved SHA-256 and hashing provider are required for integrity verification.');
    }
    const current = (await this.files.sha256(target.uri)).toLowerCase();
    return /^[a-f0-9]{64}$/.test(current) && current === target.sha256;
  }

  async remove(modelId: string, options: ModelRemovalOptions = {}): Promise<boolean> {
    const records = await this.list();
    const target = records.find((record) => record.id === modelId);
    if (!target) return false;
    if (options.deleteFile === true) {
      if (!this.files.remove) throw new Error('This storage provider does not support file deletion.');
      await this.files.remove(target.uri);
    }
    await this.storage.setItem(
      this.key,
      JSON.stringify(records.filter((record) => record.id !== modelId)),
    );
    return true;
  }
}
