import Ajv2020 from 'ajv/dist/2020';
import type { AnySchema, ValidateFunction } from 'ajv';
import addFormats from 'ajv-formats';
import type { ParsedToolCall } from '../engine/types';

export type ToolPropertyType = string;
export type ToolPropertySchema = Record<string, unknown>;
export type ToolObjectSchema = Record<string, unknown> & { type: 'object' };
export type SafeToolDefinition = {
  name: string;
  description: string;
  /** JSON Schema Draft 2020-12 object schema for the tool arguments. */
  parameters: ToolObjectSchema;
  /** Defaults to true. Tool execution is approval-gated unless explicitly disabled. */
  requiresApproval?: boolean;
};
export type ToolHandler = (args: Record<string, unknown>) => Promise<unknown> | unknown;

type RegisteredTool = {
  definition: SafeToolDefinition;
  handler: ToolHandler;
  validate: ValidateFunction;
};

const MAX_SCHEMA_CHARS = 65_536;
const MAX_SCHEMA_NODES = 4096;
const MAX_SCHEMA_DEPTH = 48;

const ajv = new Ajv2020({
  allErrors: true,
  strict: false,
  validateFormats: true,
  allowUnionTypes: true,
});
addFormats(ajv);

function isPlainObject(value: unknown): value is Record<string, unknown> {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return false;
  const prototype = Object.getPrototypeOf(value);
  return prototype === Object.prototype || prototype === null;
}

function cloneJson<T>(value: T): T {
  return JSON.parse(JSON.stringify(value)) as T;
}

function assertLocalReferences(schema: unknown): void {
  const stack: Array<{ value: unknown; depth: number }> = [{ value: schema, depth: 0 }];
  let visited = 0;

  while (stack.length > 0) {
    const current = stack.pop()!;
    visited += 1;
    if (visited > MAX_SCHEMA_NODES || current.depth > MAX_SCHEMA_DEPTH) {
      throw new Error('Tool JSON Schema exceeds the supported complexity limits.');
    }
    if (typeof current.value !== 'object' || current.value === null) continue;
    if (Array.isArray(current.value)) {
      for (const item of current.value) stack.push({ value: item, depth: current.depth + 1 });
      continue;
    }
    for (const [key, value] of Object.entries(current.value)) {
      if (key === '$ref' || key === '$dynamicRef' || key === '$recursiveRef') {
        if (typeof value !== 'string' || !value.startsWith('#')) {
          throw new Error('Tool JSON Schema references must be local; remote schema loading is disabled.');
        }
      }
      if (typeof value === 'object' && value !== null) {
        stack.push({ value, depth: current.depth + 1 });
      }
    }
  }
}

function validateDefinition(definition: SafeToolDefinition): {
  definition: SafeToolDefinition;
  validate: ValidateFunction;
} {
  if (!/^[a-zA-Z][a-zA-Z0-9_.-]{0,63}$/.test(definition.name)) {
    throw new Error('Tool name must be 1 to 64 safe identifier characters.');
  }
  if (typeof definition.description !== 'string' ||
      !definition.description.trim() || definition.description.length > 1000) {
    throw new Error('Tool description must contain 1 to 1,000 characters.');
  }
  if (!isPlainObject(definition.parameters) || definition.parameters.type !== 'object') {
    throw new Error('Tool parameters must be a JSON Schema object schema.');
  }

  let serialized: string;
  try {
    serialized = JSON.stringify(definition.parameters);
  } catch {
    throw new Error('Tool JSON Schema must contain only serializable JSON values.');
  }
  if (!serialized || serialized.length > MAX_SCHEMA_CHARS) {
    throw new Error('Tool JSON Schema exceeds the supported size limit.');
  }
  assertLocalReferences(definition.parameters);

  const schema = cloneJson(definition.parameters) as AnySchema;
  if (!ajv.validateSchema(schema)) {
    const message = ajv.errors?.[0]?.message ?? 'unknown schema error';
    throw new Error('Tool JSON Schema is invalid: ' + message);
  }

  let validate: ValidateFunction;
  try {
    validate = ajv.compile(schema);
  } catch (error) {
    const message = error instanceof Error ? error.message : 'schema compilation failed';
    throw new Error('Tool JSON Schema could not be compiled: ' + message);
  }

  return {
    definition: {
      ...definition,
      parameters: schema as ToolObjectSchema,
    },
    validate,
  };
}

/**
 * Model tool calls are proposals, not commands. Arguments are validated against
 * JSON Schema Draft 2020-12, including nested objects, arrays, composition,
 * references within the schema and standard formats. Remote refs are disabled.
 */
export class SafeToolRegistry {
  private readonly tools = new Map<string, RegisteredTool>();

  register(definition: SafeToolDefinition, handler: ToolHandler): void {
    const validated = validateDefinition(definition);
    if (this.tools.has(definition.name)) {
      throw new Error('Tool "' + definition.name + '" is already registered.');
    }
    this.tools.set(definition.name, {
      ...validated,
      handler,
    });
  }

  unregister(name: string): boolean {
    return this.tools.delete(name);
  }

  definitions(): SafeToolDefinition[] {
    return [...this.tools.values()].map(({ definition }) => cloneJson(definition));
  }

  validate(call: ParsedToolCall): {
    name: string;
    arguments: Record<string, unknown>;
    requiresApproval: boolean;
  } {
    const registered = this.tools.get(call.name);
    if (!registered) throw new Error('Tool "' + call.name + '" is not allow-listed.');
    if (!isPlainObject(call.arguments)) {
      throw new Error('Tool arguments must be a JSON object.');
    }
    let jsonArguments: Record<string, unknown>;
    try {
      jsonArguments = cloneJson(call.arguments);
    } catch {
      throw new Error('Tool arguments must contain only serializable JSON values.');
    }
    if (!registered.validate(jsonArguments)) {
      const errors = (registered.validate.errors ?? []).slice(0, 8).map((error) => {
        const location = error.instancePath || '/';
        return location + ' ' + (error.message ?? 'does not satisfy the schema');
      });
      throw new Error('Tool arguments do not match the JSON Schema: ' + errors.join('; '));
    }

    return {
      name: call.name,
      arguments: jsonArguments,
      requiresApproval: registered.definition.requiresApproval !== false,
    };
  }

  async execute(call: ParsedToolCall, userApproved = false): Promise<unknown> {
    const validated = this.validate(call);
    if (validated.requiresApproval && userApproved !== true) {
      throw new Error('Tool "' + call.name + '" requires explicit user approval.');
    }
    const registered = this.tools.get(validated.name);
    if (!registered) throw new Error('Tool "' + validated.name + '" is no longer registered.');
    return registered.handler(validated.arguments);
  }
}
