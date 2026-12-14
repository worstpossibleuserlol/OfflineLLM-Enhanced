const test = require('node:test');
const assert = require('node:assert/strict');
const { createHash } = require('node:crypto');

const {
  HuggingFaceModelCatalog,
} = require('../.test-build/models/HuggingFaceModelCatalog.js');

function digest(bytes) {
  return createHash('sha256').update(bytes).digest('hex');
}

class MemoryDownloadStore {
  constructor() {
    this.files = new Map();
    this.etags = new Map();
    this.promoted = new Map();
  }

  async getState(key) {
    const bytes = this.files.get(key);
    if (!bytes) return null;
    return { sizeBytes: bytes.length, etag: this.etags.get(key) ?? null };
  }

  async setETag(key, etag) {
    if (etag) this.etags.set(key, etag);
    else this.etags.delete(key);
  }

  async reset(key) {
    this.files.delete(key);
    this.etags.delete(key);
  }

  async append(key, chunk) {
    const previous = this.files.get(key) ?? new Uint8Array();
    const next = new Uint8Array(previous.length + chunk.length);
    next.set(previous, 0);
    next.set(chunk, previous.length);
    this.files.set(key, next);
  }

  async readPrefix(key, length) {
    return (this.files.get(key) ?? new Uint8Array()).slice(0, length);
  }

  async sha256(key) {
    return digest(this.files.get(key) ?? new Uint8Array());
  }

  async promote(key, filename) {
    const bytes = this.files.get(key);
    assert.ok(bytes);
    this.promoted.set(filename, bytes);
    this.files.delete(key);
    this.etags.delete(key);
    return 'file:///app/models/' + filename;
  }
}

function jsonResponse(value) {
  return new Response(JSON.stringify(value), {
    status: 200,
    headers: { 'Content-Type': 'application/json' },
  });
}

test('catalogue search normalizes public GGUF repositories and excludes gated results', async () => {
  const catalog = new HuggingFaceModelCatalog(async () => jsonResponse([
    { id: 'community/tiny-gguf', downloads: 100, likes: 12, gated: false },
    { id: 'private/restricted-gguf', downloads: 200, likes: 20, gated: 'manual' },
    { id: 'invalid-id', downloads: 1 },
  ]));
  const models = await catalog.searchModels('tiny', 10);
  assert.equal(models.length, 1);
  assert.equal(models[0].id, 'community/tiny-gguf');
  assert.equal(models[0].downloads, 100);
  assert.equal(models[0].gated, false);
});

test('catalogue lists GGUF siblings with LFS size and SHA-256 metadata', async () => {
  const catalog = new HuggingFaceModelCatalog(async () => jsonResponse({
    gated: false,
    siblings: [
      {
        rfilename: 'Q4/model.gguf',
        size: 12,
        lfs: { size: 123456, oid: 'sha256:' + 'a'.repeat(64) },
      },
      { rfilename: 'README.md', size: 100 },
    ],
  }));
  const files = await catalog.listGGUFFiles('community/model', 'main');
  assert.equal(files.length, 1);
  assert.equal(files[0].filename, 'Q4/model.gguf');
  assert.equal(files[0].sizeBytes, 123456);
  assert.equal(files[0].sha256, 'a'.repeat(64));
});

test('resumable download uses Range and If-Range and verifies final GGUF integrity', async () => {
  const store = new MemoryDownloadStore();
  const key = 'community/model/main/model.gguf';
  await store.append(key, new TextEncoder().encode('GG'));
  await store.setETag(key, '"etag-v1"');
  const payload = new TextEncoder().encode('UFmodel');
  const expected = new TextEncoder().encode('GGUFmodel');
  let requestHeaders;

  const catalog = new HuggingFaceModelCatalog(async (_url, init) => {
    requestHeaders = new Headers(init?.headers);
    return new Response(payload, {
      status: 206,
      headers: {
        'Content-Range': 'bytes 2-8/9',
        'Content-Length': '7',
        ETag: '"etag-v1"',
      },
    });
  });

  const result = await catalog.downloadGGUF({
    repoId: 'community/model',
    filename: 'model.gguf',
    revision: 'main',
    sizeBytes: 9,
    sha256: digest(expected),
  }, store);

  assert.equal(requestHeaders.get('Range'), 'bytes=2-');
  assert.equal(requestHeaders.get('If-Range'), '"etag-v1"');
  assert.equal(result.sizeBytes, 9);
  assert.equal(result.sha256, digest(expected));
  assert.equal(result.uri.startsWith('file:///app/models/'), true);
  assert.deepEqual(store.promoted.values().next().value, expected);
});

test('server ignoring a resume request restarts cleanly from byte zero', async () => {
  const store = new MemoryDownloadStore();
  const key = 'community/model/main/model.gguf';
  await store.append(key, new TextEncoder().encode('stale'));
  await store.setETag(key, '"old"');
  const expected = new TextEncoder().encode('GGUFfresh');
  let requestHeaders;

  const catalog = new HuggingFaceModelCatalog(async (_url, init) => {
    requestHeaders = new Headers(init?.headers);
    return new Response(expected, {
      status: 200,
      headers: { 'Content-Length': String(expected.length), ETag: '"new"' },
    });
  });

  const result = await catalog.downloadGGUF({
    repoId: 'community/model',
    filename: 'model.gguf',
    revision: 'main',
    sizeBytes: expected.length,
    sha256: digest(expected),
  }, store);

  assert.equal(requestHeaders.get('Range'), 'bytes=5-');
  assert.equal(result.sizeBytes, expected.length);
  assert.deepEqual(store.promoted.values().next().value, expected);
});

test('invalid byte ranges and invalid GGUF files are rejected safely', async () => {
  const badRangeStore = new MemoryDownloadStore();
  const key = 'community/model/main/model.gguf';
  await badRangeStore.append(key, new TextEncoder().encode('GG'));
  await badRangeStore.setETag(key, '"etag"');
  const badRangeCatalog = new HuggingFaceModelCatalog(async () => new Response(
    new TextEncoder().encode('UF'),
    { status: 206, headers: { 'Content-Range': 'bytes 0-1/4', ETag: '"etag"' } },
  ));
  await assert.rejects(() => badRangeCatalog.downloadGGUF({
    repoId: 'community/model',
    filename: 'model.gguf',
    revision: 'main',
    sizeBytes: 4,
    sha256: null,
  }, badRangeStore), /invalid byte range/i);
  assert.equal(await badRangeStore.getState(key), null);

  const badFileStore = new MemoryDownloadStore();
  const badFileCatalog = new HuggingFaceModelCatalog(async () => new Response(
    new TextEncoder().encode('not a gguf'),
    { status: 200 },
  ));
  await assert.rejects(() => badFileCatalog.downloadGGUF({
    repoId: 'community/model',
    filename: 'model.gguf',
    revision: 'main',
    sizeBytes: null,
    sha256: null,
  }, badFileStore), /GGUF magic/i);
  assert.equal(await badFileStore.getState(key), null);
});

test('catalogue rejects unsafe repository, revision and non-GGUF paths', async () => {
  const catalog = new HuggingFaceModelCatalog(async () => jsonResponse({}));
  await assert.rejects(() => catalog.listGGUFFiles('../escape/model'), /namespace\/model/i);
  await assert.rejects(() => catalog.listGGUFFiles('community/model', '../main'), /revision/i);
  await assert.rejects(() => catalog.downloadGGUF({
    repoId: 'community/model',
    filename: '../model.gguf',
    revision: 'main',
    sizeBytes: null,
    sha256: null,
  }, new MemoryDownloadStore()), /file path/i);
});
