import type { ChatMessage, GenerateOptions } from '../engine/types';

export const ASSISTANT_PROFILE_STORAGE_KEY = '@offlinellm/assistant-profiles/v1';
export const MAX_ASSISTANT_PROFILES = 50;

export type AssistantProfile = {
  id: string;
  name: string;
  description: string;
  systemPrompt: string;
  modelUri: string | null;
  allowedToolIds: string[];
  generation: {
    temperature: number;
    topP: number;
    maxTokens: number;
  };
  createdAt: string;
  updatedAt: string;
};

export type AssistantProfileInput = Omit<AssistantProfile, 'id' | 'createdAt' | 'updatedAt'> & {
  id?: string;
  createdAt?: string;
  updatedAt?: string;
};

export type KeyValueStorage = {
  getItem(key: string): Promise<string | null>;
  setItem(key: string, value: string): Promise<void>;
};

function makeId(): string {
  return `assistant-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}

function validDate(value: unknown): value is string {
  return typeof value === 'string' && Number.isFinite(Date.parse(value));
}

export function normalizeAssistantProfile(value: unknown): AssistantProfile {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) {
    throw new Error('Assistant profile must be an object.');
  }
  const item = value as Record<string, unknown>;
  const generation = item.generation as Record<string, unknown> | null;
  const name = typeof item.name === 'string' ? item.name.trim() : '';
  const description = typeof item.description === 'string' ? item.description.trim() : '';
  const systemPrompt = typeof item.systemPrompt === 'string' ? item.systemPrompt.trim() : '';
  const modelUri = item.modelUri === null ? null :
    typeof item.modelUri === 'string' && item.modelUri.trim() ? item.modelUri.trim() : null;
  const allowedToolIds = item.allowedToolIds;
  const temperature = generation?.temperature;
  const topP = generation?.topP;
  const maxTokens = generation?.maxTokens;

  if (typeof item.id !== 'string' || !item.id.trim() || item.id.length > 160) {
    throw new Error('Assistant profile id is invalid.');
  }
  if (!name || name.length > 80 || description.length > 240) {
    throw new Error('Assistant name or description is invalid.');
  }
  if (!systemPrompt || systemPrompt.length > 12_000) {
    throw new Error('Assistant system prompt must contain 1 to 12,000 characters.');
  }
  if (modelUri && modelUri.length > 2048) throw new Error('Assistant model path is too long.');
  if (!Array.isArray(allowedToolIds) || allowedToolIds.length > 64 ||
      allowedToolIds.some((id) => typeof id !== 'string' || !/^[a-zA-Z0-9_.-]{1,80}$/.test(id))) {
    throw new Error('Assistant tool allow-list is invalid.');
  }
  if (typeof temperature !== 'number' || !Number.isFinite(temperature) || temperature < 0 || temperature > 2 ||
      typeof topP !== 'number' || !Number.isFinite(topP) || topP <= 0 || topP > 1 ||
      typeof maxTokens !== 'number' || !Number.isInteger(maxTokens) || maxTokens < 1 || maxTokens > 8192) {
    throw new Error('Assistant generation settings are outside supported limits.');
  }
  if (!validDate(item.createdAt) || !validDate(item.updatedAt)) {
    throw new Error('Assistant profile timestamps are invalid.');
  }

  return {
    id: item.id,
    name,
    description,
    systemPrompt,
    modelUri,
    allowedToolIds: [...new Set(allowedToolIds as string[])],
    generation: { temperature, topP, maxTokens },
    createdAt: item.createdAt,
    updatedAt: item.updatedAt,
  };
}

export function createAssistantProfile(input: AssistantProfileInput): AssistantProfile {
  const now = new Date().toISOString();
  return normalizeAssistantProfile({
    ...input,
    id: input.id ?? makeId(),
    createdAt: input.createdAt ?? now,
    updatedAt: input.updatedAt ?? now,
  });
}

export function assistantGenerationOptions(profile: AssistantProfile): GenerateOptions {
  return {
    temperature: profile.generation.temperature,
    topP: profile.generation.topP,
    maxTokens: profile.generation.maxTokens,
  };
}

/** The selected profile supplies one system instruction; model output never edits the profile. */
export function applyAssistantProfile(
  profile: AssistantProfile,
  messages: ChatMessage[],
): ChatMessage[] {
  return [
    { role: 'system', content: profile.systemPrompt },
    ...messages.filter((message) => message.role !== 'system').map((message) => ({ ...message })),
  ];
}

export class AssistantProfileStore {
  constructor(
    private readonly storage: KeyValueStorage,
    private readonly key = ASSISTANT_PROFILE_STORAGE_KEY,
  ) {}

  async list(): Promise<AssistantProfile[]> {
    const raw = await this.storage.getItem(this.key);
    if (!raw) return [];
    let parsed: unknown;
    try { parsed = JSON.parse(raw); }
    catch { throw new Error('Saved assistant profiles are corrupt; data was left untouched.'); }
    if (!Array.isArray(parsed) || parsed.length > MAX_ASSISTANT_PROFILES) {
      throw new Error('Saved assistant profile collection is invalid; data was left untouched.');
    }
    return parsed.map(normalizeAssistantProfile);
  }

  async save(input: AssistantProfileInput | AssistantProfile): Promise<AssistantProfile> {
    const profile = createAssistantProfile({
      ...input,
      id: input.id ?? makeId(),
      updatedAt: new Date().toISOString(),
    });
    const current = await this.list();
    const exists = current.some((item) => item.id === profile.id);
    if (!exists && current.length >= MAX_ASSISTANT_PROFILES) {
      throw new Error(`A maximum of ${MAX_ASSISTANT_PROFILES} assistant profiles is supported.`);
    }
    const next = [profile, ...current.filter((item) => item.id !== profile.id)];
    await this.storage.setItem(this.key, JSON.stringify(next));
    return profile;
  }

  async remove(profileId: string): Promise<boolean> {
    const current = await this.list();
    const next = current.filter((item) => item.id !== profileId);
    if (next.length === current.length) return false;
    await this.storage.setItem(this.key, JSON.stringify(next));
    return true;
  }
}
