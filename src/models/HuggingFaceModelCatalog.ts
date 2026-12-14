export type HuggingFaceModel = {
  id: string;
  author: string | null;
  downloads: number;
  likes: number;
  gated: boolean;
  lastModified: string | null;
};

export type HuggingFaceGGUFFile = {
  repoId: string;
  filename: string;
  revision: string;
  sizeBytes: number | null;
  sha256: string | null;
};

export type PartialDownloadState = {
  sizeBytes: number;
  etag: string | null;
};

/**
 * Platform adapter for durable app-private partial files. Implementations must
 * append bytes sequentially and promote only after this module validates them.
 */
export type ResumableDownloadStore = {
  getState(key: string): Promise<PartialDownloadState | null>;
  setETag(key: string, etag: string | null): Promise<void>;
  reset(key: string): Promise<void>;
  append(key: string, bytes: Uint8Array): Promise<void>;
  readPrefix(key: string, length: number): Promise<Uint8Array>;
  sha256(key: string): Promise<string>;
  /** Must atomically move the verified partial file into its final app-private location. */
  promote(key: string, safeFilename: string): Promise<string>;
};

export type DownloadProgress = {
  bytesDownloaded: number;
  totalBytes: number | null;
  fraction: number | null;
};

export type HuggingFaceDownloadOptions = {
  signal?: AbortSignal;
  onProgress?: (progress: DownloadProgress) => void;
};

type Fetcher = (input: string | URL, init?: RequestInit) => Promise<Response>;
type JsonObject = Record<string, unknown>;

function asObject(value: unknown): JsonObject | null {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
    ? value as JsonObject
    : null;
}

function asNonNegativeSafeInteger(value: unknown): number | null {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0
    ? value
    : null;
}

function assertRepoId(repoId: string): string {
  const value = repoId.trim();
  if (!/^[A-Za-z0-9._-]{1,96}\/[A-Za-z0-9._-]{1,96}$/.test(value)) {
    throw new Error('Hugging Face repository id must use the namespace/model format.');
  }
  return value;
}

function encodePath(value: string): string {
  return value.split('/').map((part) => encodeURIComponent(part)).join('/');
}

function normalizeSha256(value: unknown): string | null {
  if (typeof value !== 'string') return null;
  const candidate = value.replace(/^sha256:/i, '').toLowerCase();
  return /^[a-f0-9]{64}$/.test(candidate) ? candidate : null;
}

function normalizeModel(value: unknown): HuggingFaceModel | null {
  const item = asObject(value);
  if (!item) return null;
  const id = typeof item.id === 'string' ? item.id : typeof item.modelId === 'string' ? item.modelId : '';
  if (!/^[A-Za-z0-9._-]{1,96}\/[A-Za-z0-9._-]{1,96}$/.test(id)) return null;
  const author = typeof item.author === 'string' ? item.author : id.split('/')[0];
  const downloads = asNonNegativeSafeInteger(item.downloads) ?? 0;
  const likes = asNonNegativeSafeInteger(item.likes) ?? 0;
  const modified = typeof item.lastModified === 'string' && Number.isFinite(Date.parse(item.lastModified))
    ? item.lastModified
    : null;
  return {
    id,
    author,
    downloads,
    likes,
    gated: item.gated === true || item.gated === 'auto' || item.gated === 'manual',
    lastModified: modified,
  };
}

function safeDownloadFilename(repoId: string, filename: string): string {
  const leaf = filename.split('/').pop() ?? '';
  const safeLeaf = leaf.replace(/[^A-Za-z0-9._-]/g, '_').slice(0, 120);
  const safeRepo = repoId.replace('/', '--').replace(/[^A-Za-z0-9._-]/g, '_');
  if (!safeLeaf.toLowerCase().endsWith('.gguf')) throw new Error('Only GGUF files can be downloaded.');
  return safeRepo + '--' + safeLeaf;
}

/**
 * Public Hugging Face Hub catalogue and resumable GGUF downloader.
 * Authentication is optional and held only in this instance; callers must not
 * persist tokens in model metadata or logs.
 */
export class HuggingFaceModelCatalog {
  private readonly endpoint: string;

  constructor(
    private readonly fetcher: Fetcher = fetch,
    endpoint = 'https://huggingface.co',
    private readonly token?: string,
  ) {
    const parsed = new URL(endpoint);
    if (parsed.protocol !== 'https:' || parsed.username || parsed.password) {
      throw new Error('Hugging Face endpoint must be an HTTPS URL without embedded credentials.');
    }
    this.endpoint = parsed.toString().replace(/\/+$/, '');
    if (token !== undefined && (!token.trim() || token.length > 4096)) {
      throw new Error('Hugging Face token is invalid.');
    }
  }

  private headers(extra: Record<string, string> = {}): Headers {
    const headers = new Headers({ Accept: 'application/json', ...extra });
    if (this.token) headers.set('Authorization', 'Bearer ' + this.token);
    return headers;
  }

  private async getJson(url: string, signal?: AbortSignal): Promise<unknown> {
    const response = await this.fetcher(url, { method: 'GET', headers: this.headers(), signal });
    if (!response.ok) throw new Error('Hugging Face request failed with HTTP ' + response.status + '.');
    try {
      return await response.json() as unknown;
    } catch {
      throw new Error('Hugging Face returned an invalid JSON response.');
    }
  }

  async searchModels(query: string, limit = 20, signal?: AbortSignal): Promise<HuggingFaceModel[]> {
    const term = query.trim();
    if (!term || term.length > 200) throw new Error('Model search must contain 1 to 200 characters.');
    if (!Number.isInteger(limit) || limit < 1 || limit > 50) throw new Error('Search limit must be between 1 and 50.');
    const url = new URL('/api/models', this.endpoint);
    url.searchParams.set('search', term);
    url.searchParams.set('filter', 'gguf');
    url.searchParams.set('sort', 'downloads');
    url.searchParams.set('direction', '-1');
    url.searchParams.set('limit', String(limit));
    const payload = await this.getJson(url.toString(), signal);
    if (!Array.isArray(payload)) throw new Error('Hugging Face model search returned an invalid result list.');
    return payload.map(normalizeModel).filter((item): item is HuggingFaceModel => item !== null && item.gated === false);
  }

  async listGGUFFiles(repoId: string, revision = 'main', signal?: AbortSignal): Promise<HuggingFaceGGUFFile[]> {
    const repository = assertRepoId(repoId);
    const rev = revision.trim();
    if (!rev || rev.length > 200 || rev.includes('..')) throw new Error('Model revision is invalid.');
    const url = new URL('/api/models/' + encodePath(repository), this.endpoint);
    url.searchParams.set('revision', rev);
    url.searchParams.set('files_metadata', 'true');
    const payload = asObject(await this.getJson(url.toString(), signal));
    if (!payload) throw new Error('Hugging Face model metadata is invalid.');
    if (payload.gated === true || payload.gated === 'auto' || payload.gated === 'manual') {
      throw new Error('This model repository is gated and cannot be downloaded anonymously.');
    }
    if (!Array.isArray(payload.siblings)) throw new Error('Hugging Face model metadata has no file list.');
    const files: HuggingFaceGGUFFile[] = [];
    for (const siblingValue of payload.siblings) {
      const sibling = asObject(siblingValue);
      if (!sibling || typeof sibling.rfilename !== 'string' ||
          !sibling.rfilename.toLowerCase().endsWith('.gguf')) continue;
      const lfs = asObject(sibling.lfs);
      const sizeBytes = asNonNegativeSafeInteger(lfs?.size) ?? asNonNegativeSafeInteger(sibling.size);
      files.push({
        repoId: repository,
        filename: sibling.rfilename,
        revision: rev,
        sizeBytes,
        sha256: normalizeSha256(lfs?.oid) ?? normalizeSha256(sibling.blob_id),
      });
    }
    return files;
  }

  async downloadGGUF(
    file: HuggingFaceGGUFFile,
    store: ResumableDownloadStore,
    options: HuggingFaceDownloadOptions = {},
  ): Promise<{ uri: string; sizeBytes: number; sha256: string }> {
    const repoId = assertRepoId(file.repoId);
    if (!file.filename.toLowerCase().endsWith('.gguf') || file.filename.startsWith('/') ||
        file.filename.split('/').some((part) => !part || part === '.' || part === '..')) {
      throw new Error('Hugging Face file path is invalid.');
    }
    const revision = file.revision.trim();
    if (!revision || revision.length > 200 || revision.includes('..')) throw new Error('Model revision is invalid.');
    if (file.sizeBytes !== null && (!Number.isSafeInteger(file.sizeBytes) || file.sizeBytes <= 0)) {
      throw new Error('Expected model file size is invalid.');
    }
    if (file.sha256 !== null && !/^[a-f0-9]{64}$/i.test(file.sha256)) {
      throw new Error('Expected model SHA-256 is invalid.');
    }
    const key = repoId + '/' + revision + '/' + file.filename;
    const url = this.endpoint + '/' + encodePath(repoId) + '/resolve/' +
      encodeURIComponent(revision) + '/' + encodePath(file.filename);

    let state = await store.getState(key);
    if (state && (!Number.isSafeInteger(state.sizeBytes) || state.sizeBytes < 0)) {
      await store.reset(key);
      await store.setETag(key, null);
      state = null;
    }
    const response = await this.fetchDownload(url, state, options.signal, store, key);
    const etag = response.headers.get('etag');
    if (etag) await store.setETag(key, etag);

    const contentRange = response.status === 206 ? response.headers.get('content-range') : null;
    let totalBytes = file.sizeBytes;
    if (contentRange) {
      const match = /^bytes (\d+)-(\d+)\/(\d+|\*)$/i.exec(contentRange);
      if (!match || Number(match[1]) !== (state?.sizeBytes ?? 0)) {
        await store.reset(key);
        await store.setETag(key, null);
        throw new Error('Hugging Face returned an invalid byte range; the partial file was reset.');
      }
      if (match[3] !== '*') totalBytes = Number(match[3]);
    } else if (response.status === 200) {
      const rawLength = response.headers.get('content-length');
      if (rawLength !== null && /^\\d+$/.test(rawLength.trim())) {
        const length = Number(rawLength);
        if (Number.isSafeInteger(length) && length > 0) totalBytes = length;
      }
    }

    const initialBytes = response.status === 206 ? (state?.sizeBytes ?? 0) : 0;
    let bytesDownloaded = initialBytes;
    options.onProgress?.({
      bytesDownloaded,
      totalBytes,
      fraction: totalBytes && totalBytes > 0 ? bytesDownloaded / totalBytes : null,
    });

    const reader = response.body?.getReader();
    if (!reader) {
      await store.reset(key);
      await store.setETag(key, null);
      throw new Error('Hugging Face response did not contain a download stream.');
    }
    try {
      while (true) {
        const chunk = await reader.read();
        if (chunk.done) break;
        if (chunk.value && chunk.value.length > 0) {
          await store.append(key, chunk.value);
          bytesDownloaded += chunk.value.length;
          options.onProgress?.({
            bytesDownloaded,
            totalBytes,
            fraction: totalBytes && totalBytes > 0 ? Math.min(1, bytesDownloaded / totalBytes) : null,
          });
        }
      }
    } finally {
      reader.releaseLock();
    }

    const completedState = await store.getState(key);
    const completedBytes = completedState?.sizeBytes ?? bytesDownloaded;
    if (totalBytes !== null && completedBytes !== totalBytes) {
      throw new Error('GGUF download is incomplete; the partial file has been retained for resume.');
    }
    const magic = await store.readPrefix(key, 4);
    if (magic.length !== 4 || magic[0] !== 0x47 || magic[1] !== 0x47 ||
        magic[2] !== 0x55 || magic[3] !== 0x46) {
      await store.reset(key);
      await store.setETag(key, null);
      throw new Error('Downloaded file does not contain the GGUF magic header.');
    }
    const digest = (await store.sha256(key)).toLowerCase();
    if (!/^[a-f0-9]{64}$/.test(digest)) throw new Error('Download store returned an invalid SHA-256 digest.');
    if (file.sha256 && digest !== file.sha256.toLowerCase()) {
      await store.reset(key);
      await store.setETag(key, null);
      throw new Error('GGUF SHA-256 verification failed; the partial file was discarded.');
    }

    const uri = await store.promote(key, safeDownloadFilename(repoId, file.filename));
    await store.setETag(key, null);
    return { uri, sizeBytes: completedBytes, sha256: digest };
  }

  private async fetchDownload(
    url: string,
    state: PartialDownloadState | null,
    signal: AbortSignal | undefined,
    store: ResumableDownloadStore,
    key: string,
  ): Promise<Response> {
    const headers = new Headers({ Accept: 'application/octet-stream' });
    if (this.token) headers.set('Authorization', 'Bearer ' + this.token);
    if (state && state.sizeBytes > 0 && state.etag) {
      headers.set('Range', 'bytes=' + state.sizeBytes + '-');
      headers.set('If-Range', state.etag);
    }
    const response = await this.fetcher(url, { method: 'GET', headers, signal });
    if (response.status === 416) {
      await store.reset(key);
      await store.setETag(key, null);
      const retry = await this.fetcher(url, {
        method: 'GET',
        headers: new Headers({
          Accept: 'application/octet-stream',
          ...(this.token ? { Authorization: 'Bearer ' + this.token } : {}),
        }),
        signal,
      });
      if (retry.status !== 200) throw new Error('Hugging Face could not restart the invalid partial download.');
      return retry;
    }
    if (!response.ok && response.status !== 206) {
      throw new Error('Hugging Face model download failed with HTTP ' + response.status + '.');
    }
    if (state && state.sizeBytes > 0) {
      if (response.status === 200) {
        await store.reset(key);
        await store.setETag(key, null);
        return response;
      }
      if (response.status !== 206) throw new Error('Hugging Face did not honor the resume request.');
      const nextETag = response.headers.get('etag');
      if (nextETag && state.etag && nextETag !== state.etag) {
        await store.reset(key);
        await store.setETag(key, null);
        const retry = await this.fetcher(url, {
          method: 'GET',
          headers: new Headers({
            Accept: 'application/octet-stream',
            ...(this.token ? { Authorization: 'Bearer ' + this.token } : {}),
          }),
          signal,
        });
        if (retry.status !== 200) throw new Error('Hugging Face model changed during resume; full restart failed.');
        return retry;
      }
    } else if (response.status !== 200) {
      throw new Error('Hugging Face returned a partial response without a matching local partial file.');
    }
    return response;
  }
}
