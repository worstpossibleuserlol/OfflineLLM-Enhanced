export type BenchmarkSample = {
  id: string;
  modelKey: string;
  deviceKey: string;
  backend: string;
  createdAt: string;
  promptTokensPerSecond: number;
  generationTokensPerSecond: number;
};

export type BenchmarkGroupSummary = {
  modelKey: string;
  deviceKey: string;
  backend: string;
  sampleCount: number;
  medianPromptTokensPerSecond: number;
  medianGenerationTokensPerSecond: number;
  latestAt: string;
};

function median(values: number[]): number {
  const sorted = [...values].sort((a, b) => a - b);
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2
    ? sorted[middle]
    : (sorted[middle - 1] + sorted[middle]) / 2;
}

/** Summarizes measured samples only; it never estimates missing benchmark results. */
export function summarizeBenchmarkHistory(
  samples: BenchmarkSample[],
): BenchmarkGroupSummary[] {
  const groups = new Map<string, BenchmarkSample[]>();
  for (const sample of samples) {
    if (!sample.id || !sample.modelKey || !sample.deviceKey || !sample.backend ||
        !Number.isFinite(Date.parse(sample.createdAt)) ||
        !Number.isFinite(sample.promptTokensPerSecond) || sample.promptTokensPerSecond < 0 ||
        !Number.isFinite(sample.generationTokensPerSecond) || sample.generationTokensPerSecond < 0) {
      continue;
    }
    const key = JSON.stringify([sample.modelKey, sample.deviceKey, sample.backend]);
    const group = groups.get(key) ?? [];
    group.push(sample);
    groups.set(key, group);
  }

  return [...groups.values()].map((group) => {
    const ordered = [...group].sort((a, b) => Date.parse(a.createdAt) - Date.parse(b.createdAt));
    return {
      modelKey: group[0].modelKey,
      deviceKey: group[0].deviceKey,
      backend: group[0].backend,
      sampleCount: group.length,
      medianPromptTokensPerSecond: median(group.map((item) => item.promptTokensPerSecond)),
      medianGenerationTokensPerSecond: median(group.map((item) => item.generationTokensPerSecond)),
      latestAt: ordered[ordered.length - 1].createdAt,
    };
  }).sort((a, b) => b.latestAt.localeCompare(a.latestAt));
}
