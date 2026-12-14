export type GpuFamily = 'mali' | 'adreno' | 'xclipse' | 'unknown';
export type Accelerator = 'cpu' | 'vulkan' | 'opencl' | 'hexagon';
export type ThermalLevel = 0 | 1 | 2 | 3 | 4 | 5 | 6;

export type RuntimeDeviceFacts = {
  manufacturer?: string;
  model?: string;
  gpuName?: string;
  totalMemoryMB?: number;
  availableMemoryMB?: number;
  cpuCores?: number;
  thermalLevel?: ThermalLevel;
  batteryPercent?: number;
  powerSaveMode?: boolean;
  charging?: boolean;
  /** Actual backend inventory reported by the installed native runtime. */
  availableAccelerators: Array<{ kind: Accelerator; deviceName: string }>;
};

export type DeviceOptimizationSettings = {
  mode: 'battery' | 'balanced' | 'performance';
  enableGpuOffload: boolean;
  requestedGpuLayers: number;
  memoryReserveMB: number;
  autoBatteryMode: boolean;
};

export type DeviceOptimizationPlan = {
  gpuFamily: GpuFamily;
  accelerator: Accelerator;
  gpuOffloadEnabled: boolean;
  gpuLayers: number;
  cpuThreads: number;
  contextTokens: number;
  batchTokens: number;
  effectiveMode: 'battery' | 'balanced' | 'performance';
  canStart: boolean;
  reason: string;
  warnings: string[];
};

export const DEFAULT_DEVICE_OPTIMIZATION_SETTINGS: DeviceOptimizationSettings = {
  mode: 'balanced',
  enableGpuOffload: false,
  requestedGpuLayers: 8,
  memoryReserveMB: 768,
  autoBatteryMode: true,
};

export function detectGpuFamily(name = ''): GpuFamily {
  const normalized = name.toLowerCase();
  if (normalized.includes('mali')) return 'mali';
  if (normalized.includes('adreno') || normalized.includes('qualcomm')) return 'adreno';
  if (normalized.includes('xclipse')) return 'xclipse';
  return 'unknown';
}

function clampInteger(value: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, Math.floor(value)));
}

function backendForFamily(family: GpuFamily): Accelerator[] {
  if (family === 'mali') return ['vulkan', 'opencl'];
  if (family === 'adreno') return ['opencl', 'vulkan'];
  if (family === 'xclipse') return ['vulkan', 'opencl'];
  return [];
}

/**
 * GPU names are only used to choose a preferred backend order. Offload is
 * enabled only when the native runtime reports a matching device, memory is
 * known, thermals are safe, and the caller explicitly opts in.
 */
export function buildDeviceOptimizationPlan(
  facts: RuntimeDeviceFacts,
  settings: DeviceOptimizationSettings = DEFAULT_DEVICE_OPTIMIZATION_SETTINGS,
): DeviceOptimizationPlan {
  const family = detectGpuFamily(facts.gpuName);
  const reserve = clampInteger(settings.memoryReserveMB, 256, 4096);
  const freeMemory = typeof facts.availableMemoryMB === 'number' &&
    Number.isFinite(facts.availableMemoryMB) && facts.availableMemoryMB > 0
    ? facts.availableMemoryMB
    : null;
  const usableMemory = freeMemory === null ? null : Math.max(0, freeMemory - reserve);
  const warnings: string[] = [];

  const lowBattery = facts.batteryPercent !== undefined &&
    Number.isFinite(facts.batteryPercent) && facts.batteryPercent <= 20 &&
    facts.charging !== true;
  const effectiveMode = settings.autoBatteryMode &&
    (facts.powerSaveMode === true || lowBattery)
    ? 'battery'
    : settings.mode;

  const preferred = backendForFamily(family);
  const matching = preferred.find((kind) => facts.availableAccelerators.some((item) =>
    item.kind === kind && detectGpuFamily(item.deviceName) === family,
  ));
  const severeThermal = facts.thermalLevel !== undefined && facts.thermalLevel >= 5;
  const moderateThermal = facts.thermalLevel !== undefined && facts.thermalLevel >= 3;
  const enoughMemory = usableMemory === null || usableMemory >= 512;
  const gpuOffloadEnabled = settings.enableGpuOffload === true &&
    matching !== undefined && freeMemory !== null && !severeThermal && enoughMemory;

  const accelerator: Accelerator = gpuOffloadEnabled ? matching! : 'cpu';
  if (settings.enableGpuOffload && !matching) {
    warnings.push('No matching GPU backend was reported by the native runtime; using CPU.');
  }
  if (settings.enableGpuOffload && freeMemory === null) {
    warnings.push('Free memory is unknown; GPU offload remains disabled for safety.');
  }
  if (severeThermal) warnings.push('Thermal pressure is high; GPU offload is disabled.');
  if (!enoughMemory) warnings.push('Available memory is below the safe loading threshold.');

  let contextTokens = usableMemory === null ? 2048 :
    usableMemory < 512 ? 512 :
    usableMemory < 900 ? 1024 :
    usableMemory < 1600 ? 2048 :
    usableMemory < 2800 ? 4096 : 8192;
  let batchTokens = usableMemory === null ? 64 :
    usableMemory < 900 ? 32 :
    usableMemory < 1600 ? 64 :
    usableMemory < 2800 ? 128 : 256;
  let cpuThreads = clampInteger((facts.cpuCores ?? 4) - 1, 1, 12);

  if (effectiveMode === 'battery') {
    contextTokens = Math.min(contextTokens, 2048);
    batchTokens = Math.min(batchTokens, 64);
    cpuThreads = Math.min(cpuThreads, 4);
  } else if (effectiveMode === 'performance' && !moderateThermal && enoughMemory) {
    contextTokens = Math.min(contextTokens, 8192);
    batchTokens = Math.min(batchTokens, 256);
  }
  if (moderateThermal && effectiveMode === 'performance') {
    warnings.push('Performance mode was limited due to elevated device temperature.');
    contextTokens = Math.min(contextTokens, 2048);
    batchTokens = Math.min(batchTokens, 64);
    cpuThreads = Math.min(cpuThreads, 4);
  }

  const gpuLayerCap = family === 'mali' ? 8 : family === 'adreno' ? 16 : 8;
  const gpuLayers = gpuOffloadEnabled
    ? clampInteger(settings.requestedGpuLayers, 1, gpuLayerCap)
    : 0;
  const canStart = enoughMemory && !severeThermal;
  const reason = !canStart
    ? 'Generation is blocked until memory or thermal pressure improves.'
    : gpuOffloadEnabled
      ? `Using runtime-reported ${accelerator.toUpperCase()} for ${family}.`
      : 'Using the conservative CPU profile until a compatible GPU backend is reported and enabled.';

  return {
    gpuFamily: family,
    accelerator,
    gpuOffloadEnabled,
    gpuLayers,
    cpuThreads,
    contextTokens,
    batchTokens,
    effectiveMode,
    canStart,
    reason,
    warnings,
  };
}
