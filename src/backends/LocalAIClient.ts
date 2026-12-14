import type { ChatMessage, GenerateOptions } from '../engine/types';

export type LocalAIEndpointOptions = {
  allowRemoteHttps?: boolean;
  apiKey?: string;
};

export type LocalAIModel = { id: string; object?: string; owned_by?: string };
export type LocalAIChatResult = {
  content: string;
  toolCalls: Array<{ id?: string; type: string; function: { name: string; arguments: string } }>;
  finishReason: string | null;
  usage?: { prompt_tokens?: number; completion_tokens?: number; total_tokens?: number };
};

function isPrivateIPv4(host: string): boolean {
  const parts = host.split('.');
  if (parts.length !== 4 || parts.some((part) => !/^\d{1,3}$/.test(part))) return false;
  const numbers = parts.map(Number);
  if (numbers.some((part) => part < 0 || part > 255)) return false;
  return numbers[0] === 10 ||
    numbers[0] === 192 && numbers[1] === 168 ||
    numbers[0] === 172 && numbers[1] >= 16 && numbers[1] <= 31 ||
    numbers[0] === 127;
}

function isPrivateOrLoopbackHost(hostname: string): boolean {
  const host = hostname.toLowerCase().replace(/^\[|\]$/g, '');
  return host === 'localhost' || host.endsWith('.localhost') ||
    host === '::1' || host.startsWith('fc') || host.startsWith('fd') ||
    host.startsWith('fe80:') || isPrivateIPv4(host);
}

/**
 * Only loopback/private-LAN HTTP endpoints are allowed by default.
 * Public endpoints require HTTPS and an explicit allowRemoteHttps opt-in.
 */
export function validateLocalAIBaseUrl(
  input: string,
  options: LocalAIEndpointOptions = {},
): string {
  let url: URL;
  try { url = new URL(input.trim()); }
  catch { throw new Error('LocalAI endpoint must be a valid URL.'); }

  if (url.protocol !== 'http:' && url.protocol !== 'https:') {
    throw new Error('LocalAI endpoint must use HTTP or HTTPS.');
  }
  if (url.username || url.password || url.search || url.hash) {
    throw new Error('Do not put credentials, query parameters, or fragments in the endpoint URL.');
  }

  const privateHost = isPrivateOrLoopbackHost(url.hostname);
  if (url.protocol === 'http:' && !privateHost) {
    throw new Error('Unencrypted HTTP is allowed only for localhost or a private LAN endpoint.');
  }
  if (!privateHost && options.allowRemoteHttps !== true) {
    throw new Error('Public endpoints are blocked by default; explicitly enable remote HTTPS access first.');
  }
  return url.toString().replace(/\/+$/, '');
}

function assertModelName(model: string): string {
  const value = model.trim();
  if (!value || value.length > 200) throw new Error('A valid LocalAI model name is required.');
  return value;
}

function assertMessages(messages: ChatMessage[]): void {
  if (!Array.isArray(messages) || messages.length === 0 || messages.length > 200) {
    throw new Error('LocalAI chat requires between 1 and 200 messages.');
  }
  let totalChars = 0;
  for (const message of messages) {
    if (!['system', 'user', 'assistant'].includes(message.role) ||
        typeof message.content !== 'string' ||
        message.content.length > 65_536) {
      throw new Error('LocalAI chat contains an invalid or oversized message.');
    }
    totalChars += message.content.length;
    if (totalChars > 1_000_000) throw new Error('LocalAI chat exceeds the 1,000,000 character request limit.');
  }
}

export class LocalAIClient {
  private readonly baseUrl: string;
  private readonly apiKey?: string;

  constructor(baseUrl: string, options: LocalAIEndpointOptions = {}) {
    const safeBase = validateLocalAIBaseUrl(baseUrl, options);
    const parsed = new URL(safeBase);
    const path = parsed.pathname.replace(/\/+$/, '');
    if (!path.endsWith('/v1')) parsed.pathname = `${path}/v1`.replace(/^\/\//, '/');
    this.baseUrl = parsed.toString().replace(/\/+$/, '');
    this.apiKey = options.apiKey;
  }

  private async request(path: string, body?: object): Promise<unknown> {
    const headers: Record<string, string> = { Accept: 'application/json' };
    if (body) headers['Content-Type'] = 'application/json';
    if (this.apiKey) headers.Authorization = `Bearer ${this.apiKey}`;

    const response = await fetch(`${this.baseUrl}${path}`, {
      method: body ? 'POST' : 'GET',
      headers,
      ...(body ? { body: JSON.stringify(body) } : {}),
    });
    const raw = await response.text();
    let data: unknown;
    try { data = raw ? JSON.parse(raw) : {}; }
    catch { throw new Error('LocalAI returned an invalid JSON response.'); }
    if (!response.ok) {
      const detail = typeof data === 'object' && data !== null &&
        typeof (data as { error?: unknown }).error === 'string'
        ? (data as { error: string }).error
        : `HTTP ${response.status}`;
      throw new Error(`LocalAI request failed: ${detail}`);
    }
    return data;
  }

  async listModels(): Promise<LocalAIModel[]> {
    const data = await this.request('/models');
    const items = (data as { data?: unknown })?.data;
    if (!Array.isArray(items)) throw new Error('LocalAI model response has no data array.');
    return items.filter((item): item is LocalAIModel =>
      typeof item === 'object' && item !== null &&
      typeof (item as LocalAIModel).id === 'string',
    );
  }

  async chat(
    model: string,
    messages: ChatMessage[],
    options: GenerateOptions = {},
  ): Promise<LocalAIChatResult> {
    assertMessages(messages);
    const maxTokens = options.maxTokens ?? 512;
    const temperature = options.temperature ?? 0.7;
    if (!Number.isInteger(maxTokens) || maxTokens < 1 || maxTokens > 8192) {
      throw new Error('maxTokens must be between 1 and 8192.');
    }
    if (!Number.isFinite(temperature) || temperature < 0 || temperature > 2) {
      throw new Error('temperature must be between 0 and 2.');
    }
    if (options.topP !== undefined && (!Number.isFinite(options.topP) || options.topP <= 0 || options.topP > 1)) {
      throw new Error('topP must be greater than 0 and no greater than 1.');
    }

    const payload = {
      model: assertModelName(model),
      messages: messages.map(({ role, content }) => ({ role, content })),
      max_tokens: maxTokens,
      temperature,
      ...(options.topP !== undefined ? { top_p: options.topP } : {}),
      ...(options.tools ? { tools: options.tools } : {}),
      ...(options.responseFormat ? { response_format: options.responseFormat } : {}),
    };
    const data = await this.request('/chat/completions', payload);
    const choice = (data as {
      choices?: Array<{ message?: { content?: unknown; tool_calls?: unknown }; finish_reason?: unknown }>;
      usage?: LocalAIChatResult['usage'];
    })?.choices?.[0];
    const toolCalls = Array.isArray(choice?.message?.tool_calls)
      ? choice.message.tool_calls.filter((item): item is LocalAIChatResult['toolCalls'][number] =>
          typeof item === 'object' && item !== null &&
          typeof (item as LocalAIChatResult['toolCalls'][number]).function?.name === 'string' &&
          typeof (item as LocalAIChatResult['toolCalls'][number]).function?.arguments === 'string',
        )
      : [];
    const content = typeof choice?.message?.content === 'string' ? choice.message.content : '';
    if (!choice || (!content && toolCalls.length === 0)) {
      throw new Error('LocalAI response contains neither assistant text nor a valid tool call.');
    }
    return {
      content,
      toolCalls,
      finishReason: typeof choice.finish_reason === 'string' ? choice.finish_reason : null,
      ...((data as { usage?: LocalAIChatResult['usage'] }).usage
        ? { usage: (data as { usage: LocalAIChatResult['usage'] }).usage }
        : {}),
    };
  }
}
