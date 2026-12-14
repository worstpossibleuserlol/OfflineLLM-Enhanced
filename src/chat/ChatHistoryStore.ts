import type { KeyValueStorage } from '../assistants/AssistantProfiles';
import type { ChatRole } from '../engine/types';

export const CHAT_HISTORY_STORAGE_KEY = '@offlinellm/chat-history/v1';
export const MAX_CHAT_THREADS = 500;
export const MAX_CHAT_BRANCHES = 2000;
export const MAX_CHAT_MESSAGES = 50_000;
export const MAX_CHAT_MESSAGE_CHARS = 200_000;

export type StoredChatMessage = {
  id: string;
  threadId: string;
  parentMessageId: string | null;
  role: ChatRole;
  content: string;
  createdAt: string;
};

export type ChatBranch = {
  id: string;
  threadId: string;
  name: string;
  headMessageId: string | null;
  parentBranchId: string | null;
  createdAt: string;
  updatedAt: string;
};

export type ChatThread = {
  id: string;
  title: string;
  createdAt: string;
  updatedAt: string;
};

type ChatHistoryState = {
  version: 1;
  threads: ChatThread[];
  branches: ChatBranch[];
  messages: StoredChatMessage[];
};

export type ChatHistoryLimits = {
  maxThreads?: number;
  maxBranches?: number;
  maxMessages?: number;
  maxMessageChars?: number;
};

function makeId(prefix: string): string {
  return prefix + '-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 12);
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function validTimestamp(value: unknown): value is string {
  return typeof value === 'string' && Number.isFinite(Date.parse(value));
}

function normalizeState(raw: string | null): ChatHistoryState {
  if (!raw) return { version: 1, threads: [], branches: [], messages: [] };
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    throw new Error('Saved chat history is corrupt; the original data was left untouched.');
  }
  if (!isRecord(parsed) || parsed.version !== 1 ||
      !Array.isArray(parsed.threads) || !Array.isArray(parsed.branches) ||
      !Array.isArray(parsed.messages) ||
      parsed.threads.length > MAX_CHAT_THREADS ||
      parsed.branches.length > MAX_CHAT_BRANCHES ||
      parsed.messages.length > MAX_CHAT_MESSAGES) {
    throw new Error('Saved chat history has an unsupported or invalid format; original data was left untouched.');
  }

  const threads = parsed.threads.map((value): ChatThread => {
    if (!isRecord(value) || typeof value.id !== 'string' || !value.id.trim() ||
        typeof value.title !== 'string' || !value.title.trim() || value.title.length > 160 ||
        !validTimestamp(value.createdAt) || !validTimestamp(value.updatedAt)) {
      throw new Error('Saved chat thread is invalid; original data was left untouched.');
    }
    return {
      id: value.id,
      title: value.title,
      createdAt: value.createdAt,
      updatedAt: value.updatedAt,
    };
  });

  const threadIds = new Set<string>();
  for (const thread of threads) {
    if (threadIds.has(thread.id)) throw new Error('Saved chat history has duplicate thread ids.');
    threadIds.add(thread.id);
  }

  const branches = parsed.branches.map((value): ChatBranch => {
    if (!isRecord(value) || typeof value.id !== 'string' || !value.id.trim() ||
        typeof value.threadId !== 'string' || !threadIds.has(value.threadId) ||
        typeof value.name !== 'string' || !value.name.trim() || value.name.length > 100 ||
        !(value.headMessageId === null || typeof value.headMessageId === 'string') ||
        !(value.parentBranchId === null || typeof value.parentBranchId === 'string') ||
        !validTimestamp(value.createdAt) || !validTimestamp(value.updatedAt)) {
      throw new Error('Saved chat branch is invalid; original data was left untouched.');
    }
    return {
      id: value.id,
      threadId: value.threadId,
      name: value.name,
      headMessageId: value.headMessageId,
      parentBranchId: value.parentBranchId,
      createdAt: value.createdAt,
      updatedAt: value.updatedAt,
    };
  });

  const branchIds = new Set<string>();
  for (const branch of branches) {
    if (branchIds.has(branch.id)) throw new Error('Saved chat history has duplicate branch ids.');
    branchIds.add(branch.id);
    if (branch.parentBranchId !== null && !branchIds.has(branch.parentBranchId) &&
        !branches.some((candidate) => candidate.id === branch.parentBranchId)) {
      throw new Error('Saved chat branch references a missing parent branch.');
    }
  }

  const messageIds = new Set<string>();
  const messages = parsed.messages.map((value): StoredChatMessage => {
    if (!isRecord(value) || typeof value.id !== 'string' || !value.id.trim() ||
        typeof value.threadId !== 'string' || !threadIds.has(value.threadId) ||
        !(value.parentMessageId === null || typeof value.parentMessageId === 'string') ||
        !['system', 'user', 'assistant'].includes(String(value.role)) ||
        typeof value.content !== 'string' || value.content.length > MAX_CHAT_MESSAGE_CHARS ||
        !validTimestamp(value.createdAt)) {
      throw new Error('Saved chat message is invalid; original data was left untouched.');
    }
    if (messageIds.has(value.id)) throw new Error('Saved chat history has duplicate message ids.');
    messageIds.add(value.id);
    return {
      id: value.id,
      threadId: value.threadId,
      parentMessageId: value.parentMessageId,
      role: value.role as ChatRole,
      content: value.content,
      createdAt: value.createdAt,
    };
  });

  const messageById = new Map(messages.map((message) => [message.id, message]));
  for (const message of messages) {
    if (message.parentMessageId !== null) {
      const parent = messageById.get(message.parentMessageId);
      if (!parent || parent.threadId !== message.threadId) {
        throw new Error('Saved chat history contains a broken message chain.');
      }
    }
  }
  for (const branch of branches) {
    if (branch.headMessageId !== null) {
      const head = messageById.get(branch.headMessageId);
      if (!head || head.threadId !== branch.threadId) {
        throw new Error('Saved chat branch points to a missing or foreign message.');
      }
    }
  }

  return { version: 1, threads, branches, messages };
}

/**
 * Stores conversations as immutable message nodes linked by parent ids.
 * Branches only move their head pointer; edits and regeneration create a new
 * branch and never rewrite the source conversation.
 */
export class ChatHistoryStore {
  private tail: Promise<void> = Promise.resolve();

  constructor(
    private readonly storage: KeyValueStorage,
    private readonly key = CHAT_HISTORY_STORAGE_KEY,
    private readonly limits: ChatHistoryLimits = {},
  ) {
    for (const [name, maximum, hardMaximum] of [
      ['maxThreads', limits.maxThreads ?? MAX_CHAT_THREADS, MAX_CHAT_THREADS],
      ['maxBranches', limits.maxBranches ?? MAX_CHAT_BRANCHES, MAX_CHAT_BRANCHES],
      ['maxMessages', limits.maxMessages ?? MAX_CHAT_MESSAGES, MAX_CHAT_MESSAGES],
      ['maxMessageChars', limits.maxMessageChars ?? MAX_CHAT_MESSAGE_CHARS, MAX_CHAT_MESSAGE_CHARS],
    ] as const) {
      if (!Number.isInteger(maximum) || maximum < 1 || maximum > hardMaximum) {
        throw new Error('Chat history ' + name + ' limit is invalid.');
      }
    }
  }

  private async exclusive<T>(operation: () => Promise<T>): Promise<T> {
    const previous = this.tail;
    let release!: () => void;
    this.tail = new Promise<void>((resolve) => { release = resolve; });
    await previous;
    try {
      return await operation();
    } finally {
      release();
    }
  }

  private async read(): Promise<ChatHistoryState> {
    return normalizeState(await this.storage.getItem(this.key));
  }

  private async write(state: ChatHistoryState): Promise<void> {
    await this.storage.setItem(this.key, JSON.stringify(state));
  }

  private branch(state: ChatHistoryState, branchId: string): ChatBranch {
    const branch = state.branches.find((item) => item.id === branchId);
    if (!branch) throw new Error('Chat branch was not found.');
    return branch;
  }

  private pathToHead(state: ChatHistoryState, branch: ChatBranch): StoredChatMessage[] {
    const messageById = new Map(state.messages.map((message) => [message.id, message]));
    const reversed: StoredChatMessage[] = [];
    const visited = new Set<string>();
    let currentId = branch.headMessageId;
    while (currentId !== null) {
      if (visited.has(currentId)) throw new Error('Chat history contains a message cycle.');
      visited.add(currentId);
      const message = messageById.get(currentId);
      if (!message || message.threadId !== branch.threadId) {
        throw new Error('Chat branch references a missing message.');
      }
      reversed.push(message);
      currentId = message.parentMessageId;
      if (reversed.length > (this.limits.maxMessages ?? MAX_CHAT_MESSAGES)) {
        throw new Error('Chat branch exceeds the supported history length.');
      }
    }
    return reversed.reverse();
  }

  async createThread(title = 'New chat'): Promise<{ thread: ChatThread; branch: ChatBranch }> {
    return this.exclusive(async () => {
      const state = await this.read();
      if (state.threads.length >= (this.limits.maxThreads ?? MAX_CHAT_THREADS)) {
        throw new Error('Chat thread limit reached.');
      }
      if (state.branches.length >= (this.limits.maxBranches ?? MAX_CHAT_BRANCHES)) {
        throw new Error('Chat branch limit reached.');
      }
      const normalizedTitle = title.trim();
      if (!normalizedTitle || normalizedTitle.length > 160) throw new Error('Chat title is invalid.');
      const now = new Date().toISOString();
      const thread: ChatThread = {
        id: makeId('thread'),
        title: normalizedTitle,
        createdAt: now,
        updatedAt: now,
      };
      const branch: ChatBranch = {
        id: makeId('branch'),
        threadId: thread.id,
        name: 'Main',
        headMessageId: null,
        parentBranchId: null,
        createdAt: now,
        updatedAt: now,
      };
      state.threads.unshift(thread);
      state.branches.push(branch);
      await this.write(state);
      return { thread, branch };
    });
  }

  async listThreads(): Promise<ChatThread[]> {
    return this.exclusive(async () => {
      const state = await this.read();
      return [...state.threads].sort((a, b) => b.updatedAt.localeCompare(a.updatedAt));
    });
  }

  async listBranches(threadId: string): Promise<ChatBranch[]> {
    return this.exclusive(async () => {
      const state = await this.read();
      if (!state.threads.some((thread) => thread.id === threadId)) throw new Error('Chat thread was not found.');
      return state.branches.filter((branch) => branch.threadId === threadId)
        .sort((a, b) => a.createdAt.localeCompare(b.createdAt));
    });
  }

  async getMessages(branchId: string): Promise<StoredChatMessage[]> {
    return this.exclusive(async () => {
      const state = await this.read();
      return this.pathToHead(state, this.branch(state, branchId));
    });
  }

  async appendMessage(
    branchId: string,
    role: ChatRole,
    content: string,
  ): Promise<StoredChatMessage> {
    return this.exclusive(async () => {
      if (!['system', 'user', 'assistant'].includes(role)) throw new Error('Chat message role is invalid.');
      if (typeof content !== 'string' || !content.trim() ||
          content.length > (this.limits.maxMessageChars ?? MAX_CHAT_MESSAGE_CHARS)) {
        throw new Error('Chat message is empty or exceeds the supported character limit.');
      }
      const state = await this.read();
      const branch = this.branch(state, branchId);
      if (state.messages.length >= (this.limits.maxMessages ?? MAX_CHAT_MESSAGES)) {
        throw new Error('Chat message limit reached.');
      }
      const now = new Date().toISOString();
      const message: StoredChatMessage = {
        id: makeId('message'),
        threadId: branch.threadId,
        parentMessageId: branch.headMessageId,
        role,
        content,
        createdAt: now,
      };
      branch.headMessageId = message.id;
      branch.updatedAt = now;
      const thread = state.threads.find((item) => item.id === branch.threadId)!;
      thread.updatedAt = now;
      if (thread.title === 'New chat' && role === 'user') thread.title = content.trim().slice(0, 80);
      state.messages.push(message);
      await this.write(state);
      return message;
    });
  }

  private createBranchAt(
    state: ChatHistoryState,
    source: ChatBranch,
    headMessageId: string | null,
    name: string,
  ): ChatBranch {
    if (state.branches.length >= (this.limits.maxBranches ?? MAX_CHAT_BRANCHES)) {
      throw new Error('Chat branch limit reached.');
    }
    const branchName = name.trim();
    if (!branchName || branchName.length > 100) throw new Error('Chat branch name is invalid.');
    const now = new Date().toISOString();
    const branch: ChatBranch = {
      id: makeId('branch'),
      threadId: source.threadId,
      name: branchName,
      headMessageId,
      parentBranchId: source.id,
      createdAt: now,
      updatedAt: now,
    };
    state.branches.push(branch);
    return branch;
  }

  async forkBranch(branchId: string, fromMessageId: string, name = 'Branch'): Promise<ChatBranch> {
    return this.exclusive(async () => {
      const state = await this.read();
      const source = this.branch(state, branchId);
      const path = this.pathToHead(state, source);
      if (!path.some((message) => message.id === fromMessageId)) {
        throw new Error('A branch can only be created from a message on the selected branch.');
      }
      const branch = this.createBranchAt(state, source, fromMessageId, name);
      await this.write(state);
      return branch;
    });
  }

  async editUserMessage(
    branchId: string,
    messageId: string,
    replacementContent: string,
    branchName = 'Edited message',
  ): Promise<{ branch: ChatBranch; message: StoredChatMessage }> {
    return this.exclusive(async () => {
      if (typeof replacementContent !== 'string' || !replacementContent.trim() ||
          replacementContent.length > (this.limits.maxMessageChars ?? MAX_CHAT_MESSAGE_CHARS)) {
        throw new Error('Replacement message is empty or too long.');
      }
      const state = await this.read();
      const source = this.branch(state, branchId);
      const path = this.pathToHead(state, source);
      const target = path.find((message) => message.id === messageId);
      if (!target || target.role !== 'user') throw new Error('Only a user message on this branch can be edited.');
      if (state.messages.length >= (this.limits.maxMessages ?? MAX_CHAT_MESSAGES)) {
        throw new Error('Chat message limit reached.');
      }
      const branch = this.createBranchAt(state, source, target.parentMessageId, branchName);
      const now = new Date().toISOString();
      const message: StoredChatMessage = {
        id: makeId('message'),
        threadId: source.threadId,
        parentMessageId: target.parentMessageId,
        role: 'user',
        content: replacementContent,
        createdAt: now,
      };
      branch.headMessageId = message.id;
      branch.updatedAt = now;
      state.messages.push(message);
      await this.write(state);
      return { branch, message };
    });
  }

  /** Fork at the chosen user turn so the UI can request a fresh assistant response. */
  async prepareRegeneration(branchId: string, userMessageId: string): Promise<ChatBranch> {
    return this.exclusive(async () => {
      const state = await this.read();
      const source = this.branch(state, branchId);
      const path = this.pathToHead(state, source);
      const target = path.find((message) => message.id === userMessageId);
      if (!target || target.role !== 'user') {
        throw new Error('Regeneration must start from a user message on the selected branch.');
      }
      const branch = this.createBranchAt(state, source, target.id, 'Regenerate response');
      await this.write(state);
      return branch;
    });
  }
}
