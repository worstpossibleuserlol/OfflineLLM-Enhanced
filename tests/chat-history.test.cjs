const test = require('node:test');
const assert = require('node:assert/strict');
const { ChatHistoryStore } = require('../.test-build/chat/ChatHistoryStore.js');

function memoryStorage() {
  const values = new Map();
  return {
    values,
    getItem: async (key) => values.get(key) ?? null,
    setItem: async (key, value) => { values.set(key, value); },
  };
}

test('chat history persists threads and ordered messages', async () => {
  const storage = memoryStorage();
  const first = new ChatHistoryStore(storage);
  const { thread, branch } = await first.createThread('Local model notes');
  const user = await first.appendMessage(branch.id, 'user', 'Explain GGUF quantization.');
  const assistant = await first.appendMessage(branch.id, 'assistant', 'Quantization reduces weight precision.');

  const reopened = new ChatHistoryStore(storage);
  const messages = await reopened.getMessages(branch.id);
  assert.equal(messages.length, 2);
  assert.equal(messages[0].id, user.id);
  assert.equal(messages[1].id, assistant.id);
  assert.equal((await reopened.listThreads())[0].id, thread.id);
});

test('editing a user message creates a branch and preserves the original history', async () => {
  const store = new ChatHistoryStore(memoryStorage());
  const { branch } = await store.createThread();
  const initial = await store.appendMessage(branch.id, 'user', 'What is Vulkan?');
  await store.appendMessage(branch.id, 'assistant', 'A graphics and compute API.');

  const edited = await store.editUserMessage(branch.id, initial.id, 'What is Vulkan compute?');
  const originalMessages = await store.getMessages(branch.id);
  const editedMessages = await store.getMessages(edited.branch.id);

  assert.equal(originalMessages.length, 2);
  assert.equal(originalMessages[0].content, 'What is Vulkan?');
  assert.equal(originalMessages[1].role, 'assistant');
  assert.equal(editedMessages.length, 1);
  assert.equal(editedMessages[0].content, 'What is Vulkan compute?');
  assert.equal(edited.branch.parentBranchId, branch.id);
});

test('regeneration branches at the selected user turn before the assistant response', async () => {
  const store = new ChatHistoryStore(memoryStorage());
  const { branch } = await store.createThread();
  const user = await store.appendMessage(branch.id, 'user', 'Summarize this document.');
  await store.appendMessage(branch.id, 'assistant', 'Original answer.');

  const regeneration = await store.prepareRegeneration(branch.id, user.id);
  const messages = await store.getMessages(regeneration.id);

  assert.equal(messages.length, 1);
  assert.equal(messages[0].id, user.id);
  assert.equal(regeneration.name, 'Regenerate response');
});

test('branching is restricted to messages on the selected branch', async () => {
  const store = new ChatHistoryStore(memoryStorage());
  const { branch } = await store.createThread();
  const user = await store.appendMessage(branch.id, 'user', 'First question.');
  const child = await store.forkBranch(branch.id, user.id, 'Alternative');
  const other = await store.appendMessage(child.id, 'user', 'Alternative follow-up.');

  await assert.rejects(
    () => store.forkBranch(branch.id, other.id, 'Invalid'),
    /selected branch/i,
  );
  await assert.rejects(
    () => store.prepareRegeneration(branch.id, other.id),
    /user message/i,
  );
});

test('concurrent appends are serialized and preserve every message', async () => {
  const store = new ChatHistoryStore(memoryStorage());
  const { branch } = await store.createThread();
  await Promise.all(Array.from({ length: 30 }, (_, index) =>
    store.appendMessage(branch.id, 'user', 'Message ' + index),
  ));
  const messages = await store.getMessages(branch.id);
  assert.equal(messages.length, 30);
  assert.equal(new Set(messages.map((message) => message.id)).size, 30);
});

test('chat history enforces limits and rejects corrupt saved state', async () => {
  const storage = memoryStorage();
  const limited = new ChatHistoryStore(storage, undefined, {
    maxThreads: 1,
    maxBranches: 2,
    maxMessages: 2,
    maxMessageChars: 20,
  });
  const { branch } = await limited.createThread();
  await limited.appendMessage(branch.id, 'user', 'A short message');
  await assert.rejects(() => limited.appendMessage(branch.id, 'assistant', 'This message is definitely too long.'), /character limit/i);
  await limited.appendMessage(branch.id, 'assistant', 'Fine');
  await assert.rejects(() => limited.appendMessage(branch.id, 'user', 'One too many'), /message limit/i);
  await assert.rejects(() => limited.createThread('Another'), /thread limit/i);

  const badStorage = memoryStorage();
  badStorage.values.set('@offlinellm/chat-history/v1', '{broken json');
  const corrupted = new ChatHistoryStore(badStorage);
  await assert.rejects(() => corrupted.listThreads(), /corrupt/i);
  assert.equal(badStorage.values.get('@offlinellm/chat-history/v1'), '{broken json');
});
