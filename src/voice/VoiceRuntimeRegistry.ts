export type VoiceCapability = 'speech-to-text' | 'text-to-speech';
export type VoiceEngineDescriptor = {
  id: string;
  name: string;
  capability: VoiceCapability;
  offline: boolean;
  supportedLocales: string[];
  minimumMemoryMB: number;
};
export type SpeechRecognitionResult = {
  text: string;
  detectedLocale?: string;
  durationMs: number;
};
export type SpeechSynthesisResult = {
  audioUri: string;
  durationMs: number;
};
export type SpeechRecognitionOptions = {
  locale?: string;
  maxDurationMs?: number;
};
export type SpeechSynthesisOptions = {
  locale?: string;
  voiceId?: string;
  speed?: number;
};
export type VoiceEngineAdapter = {
  descriptor: VoiceEngineDescriptor;
  isAvailable(): Promise<boolean>;
  transcribe?(audioUri: string, options?: SpeechRecognitionOptions): Promise<SpeechRecognitionResult>;
  synthesize?(text: string, options?: SpeechSynthesisOptions): Promise<SpeechSynthesisResult>;
};

export type VoiceRuntimeFacts = {
  offlineOnly: boolean;
  availableMemoryMB: number;
};

function normalizeDescriptor(descriptor: VoiceEngineDescriptor): VoiceEngineDescriptor {
  if (!/^[a-zA-Z][a-zA-Z0-9_.-]{0,63}$/.test(descriptor.id) ||
      !descriptor.name.trim() || descriptor.name.length > 100 ||
      !['speech-to-text', 'text-to-speech'].includes(descriptor.capability) ||
      !Number.isFinite(descriptor.minimumMemoryMB) || descriptor.minimumMemoryMB < 0 ||
      !Array.isArray(descriptor.supportedLocales) || descriptor.supportedLocales.length > 128 ||
      descriptor.supportedLocales.some((locale) => typeof locale !== 'string' || locale.length > 35)) {
    throw new Error('Voice engine descriptor is invalid.');
  }
  return {
    ...descriptor,
    supportedLocales: [...new Set(descriptor.supportedLocales.map((locale) => locale.toLowerCase()))],
  };
}

/**
 * Registers native ASR/TTS engines without bundling a specific speech runtime.
 * Network-backed adapters are excluded whenever offlineOnly is enabled.
 */
export class VoiceRuntimeRegistry {
  private readonly adapters = new Map<string, VoiceEngineAdapter>();

  register(adapter: VoiceEngineAdapter): void {
    const descriptor = normalizeDescriptor(adapter.descriptor);
    if (this.adapters.has(descriptor.id)) {
      throw new Error('Voice engine "' + descriptor.id + '" is already registered.');
    }
    if (descriptor.capability === 'speech-to-text' && !adapter.transcribe) {
      throw new Error('Speech-to-text adapters must implement transcribe().');
    }
    if (descriptor.capability === 'text-to-speech' && !adapter.synthesize) {
      throw new Error('Text-to-speech adapters must implement synthesize().');
    }
    this.adapters.set(descriptor.id, { ...adapter, descriptor });
  }

  unregister(id: string): boolean {
    return this.adapters.delete(id);
  }

  async available(
    capability: VoiceCapability,
    facts: VoiceRuntimeFacts,
  ): Promise<VoiceEngineDescriptor[]> {
    if (!Number.isFinite(facts.availableMemoryMB) || facts.availableMemoryMB < 0) {
      throw new Error('Voice runtime requires a valid available-memory measurement.');
    }
    const result: VoiceEngineDescriptor[] = [];
    for (const adapter of this.adapters.values()) {
      const descriptor = adapter.descriptor;
      if (descriptor.capability !== capability ||
          (facts.offlineOnly && !descriptor.offline) ||
          descriptor.minimumMemoryMB > facts.availableMemoryMB) continue;
      if (await adapter.isAvailable()) result.push({ ...descriptor, supportedLocales: [...descriptor.supportedLocales] });
    }
    return result;
  }

  async transcribe(
    id: string,
    audioUri: string,
    facts: VoiceRuntimeFacts,
    options: SpeechRecognitionOptions = {},
  ): Promise<SpeechRecognitionResult> {
    if (typeof audioUri !== 'string' || !audioUri.startsWith('file://') || audioUri.length > 4096) {
      throw new Error('Speech input must be a local file:// audio URI.');
    }
    const adapter = this.requireAdapter(id, 'speech-to-text', facts);
    if (!adapter.transcribe) throw new Error('Selected engine does not provide speech recognition.');
    const result = await adapter.transcribe(audioUri, options);
    if (typeof result.text !== 'string' || !Number.isFinite(result.durationMs) || result.durationMs < 0) {
      throw new Error('Speech engine returned an invalid transcription result.');
    }
    return result;
  }

  async synthesize(
    id: string,
    text: string,
    facts: VoiceRuntimeFacts,
    options: SpeechSynthesisOptions = {},
  ): Promise<SpeechSynthesisResult> {
    if (!text.trim() || text.length > 20_000) throw new Error('Text-to-speech input is empty or too long.');
    const adapter = this.requireAdapter(id, 'text-to-speech', facts);
    if (!adapter.synthesize) throw new Error('Selected engine does not provide speech synthesis.');
    const result = await adapter.synthesize(text, options);
    if (typeof result.audioUri !== 'string' || !result.audioUri.startsWith('file://') ||
        !Number.isFinite(result.durationMs) || result.durationMs < 0) {
      throw new Error('Speech engine returned an invalid audio result.');
    }
    return result;
  }

  private requireAdapter(
    id: string,
    capability: VoiceCapability,
    facts: VoiceRuntimeFacts,
  ): VoiceEngineAdapter {
    if (!Number.isFinite(facts.availableMemoryMB) || facts.availableMemoryMB < 0) {
      throw new Error('Voice runtime requires a valid available-memory measurement.');
    }
    const adapter = this.adapters.get(id);
    if (!adapter || adapter.descriptor.capability !== capability) {
      throw new Error('Requested voice engine is not registered for this capability.');
    }
    if (facts.offlineOnly && !adapter.descriptor.offline) {
      throw new Error('Offline-only mode blocks network speech engines.');
    }
    if (facts.availableMemoryMB < adapter.descriptor.minimumMemoryMB) {
      throw new Error('Insufficient available memory for the selected speech engine.');
    }
    return adapter;
  }
}
