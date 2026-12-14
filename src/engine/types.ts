export type ChatRole = 'system' | 'user' | 'assistant';
export type ChatMessage = { role: ChatRole; content: string };
export type GenerateOptions = {
  maxTokens?: number;
  temperature?: number;
  topP?: number;
  tools?: object;
  responseFormat?: {
    type: 'text' | 'json_object' | 'json_schema';
    json_schema?: { strict?: boolean; schema: object };
    schema?: object;
  };
};
export type ParsedToolCall = {
  id?: string;
  name: string;
  arguments: Record<string, unknown>;
};
