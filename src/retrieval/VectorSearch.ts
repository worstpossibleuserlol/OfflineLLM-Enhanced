export type EmbeddedDocument = {
  id: string;
  text: string;
  embedding: number[];
  metadata?: Record<string, unknown>;
};
export type RankedDocument = EmbeddedDocument & { score: number };

function validateVector(vector: number[], label: string): void {
  if (!Array.isArray(vector) || vector.length === 0) {
    throw new Error(`${label} must be a non-empty vector.`);
  }
  if (vector.some((value) => !Number.isFinite(value))) {
    throw new Error(`${label} contains a non-finite value.`);
  }
}

export function cosineSimilarity(left: number[], right: number[]): number {
  validateVector(left, 'Left vector');
  validateVector(right, 'Right vector');
  if (left.length !== right.length) throw new Error('Vector dimensions must match.');

  let dot = 0;
  let leftNorm = 0;
  let rightNorm = 0;
  for (let i = 0; i < left.length; i += 1) {
    dot += left[i] * right[i];
    leftNorm += left[i] * left[i];
    rightNorm += right[i] * right[i];
  }
  const denominator = Math.sqrt(leftNorm) * Math.sqrt(rightNorm);
  return denominator === 0 ? 0 : dot / denominator;
}

export function rankDocumentsByEmbedding(
  queryEmbedding: number[],
  documents: EmbeddedDocument[],
  limit = 5,
): RankedDocument[] {
  validateVector(queryEmbedding, 'Query embedding');
  if (!Number.isInteger(limit) || limit < 1 || limit > 100) {
    throw new Error('Result limit must be an integer from 1 to 100.');
  }
  return documents
    .map((document) => ({
      ...document,
      score: cosineSimilarity(queryEmbedding, document.embedding),
    }))
    .sort((a, b) => b.score - a.score)
    .slice(0, limit);
}


export type HybridSearchOptions = {
  semanticWeight?: number;
  lexicalWeight?: number;
  k1?: number;
  b?: number;
};

export type HybridRankedDocument = RankedDocument & {
  semanticScore: number;
  lexicalScore: number;
};

function lexicalTokens(text: string): string[] {
  return (text.toLocaleLowerCase().match(/[\p{L}\p{N}]+/gu) ?? [])
    .filter((token) => token.length <= 64);
}

/**
 * Combines cosine similarity and BM25 lexical relevance. BM25 uses term
 * frequency, inverse document frequency and document-length normalization.
 * Scores are normalized to [0, 1] before weighted fusion.
 */
export function rankDocumentsHybrid(
  queryText: string,
  queryEmbedding: number[],
  documents: EmbeddedDocument[],
  limit = 5,
  options: HybridSearchOptions = {},
): HybridRankedDocument[] {
  const query = queryText.trim();
  if (!query || query.length > 12_000) throw new Error('Hybrid search query is empty or too long.');
  if (!Number.isInteger(limit) || limit < 1 || limit > 100) {
    throw new Error('Result limit must be an integer from 1 to 100.');
  }

  const semanticWeight = options.semanticWeight ?? 0.65;
  const lexicalWeight = options.lexicalWeight ?? 0.35;
  const k1 = options.k1 ?? 1.2;
  const b = options.b ?? 0.75;
  if (![semanticWeight, lexicalWeight].every(Number.isFinite) ||
      semanticWeight < 0 || lexicalWeight < 0 ||
      semanticWeight + lexicalWeight <= 0 ||
      !Number.isFinite(k1) || k1 <= 0 ||
      !Number.isFinite(b) || b < 0 || b > 1) {
    throw new Error('Hybrid retrieval weights or BM25 parameters are invalid.');
  }

  validateVector(queryEmbedding, 'Query embedding');
  const queryTerms = [...new Set(lexicalTokens(query))];
  const tokenized = documents.map((document) => lexicalTokens(document.text));
  const averageLength = tokenized.length
    ? tokenized.reduce((sum, terms) => sum + terms.length, 0) / tokenized.length
    : 0;

  const documentFrequency = new Map<string, number>();
  for (const terms of tokenized) {
    for (const term of new Set(terms)) {
      documentFrequency.set(term, (documentFrequency.get(term) ?? 0) + 1);
    }
  }

  const rawLexicalScores = tokenized.map((terms) => {
    if (terms.length === 0 || queryTerms.length === 0) return 0;
    const frequencies = new Map<string, number>();
    for (const term of terms) frequencies.set(term, (frequencies.get(term) ?? 0) + 1);
    let score = 0;
    for (const term of queryTerms) {
      const frequency = frequencies.get(term) ?? 0;
      if (frequency === 0) continue;
      const df = documentFrequency.get(term) ?? 0;
      const idf = Math.log(1 + (tokenized.length - df + 0.5) / (df + 0.5));
      const denominator = frequency + k1 * (
        1 - b + b * (averageLength > 0 ? terms.length / averageLength : 0)
      );
      score += idf * (frequency * (k1 + 1)) / denominator;
    }
    return score;
  });
  const maximumLexicalScore = Math.max(0, ...rawLexicalScores);
  const totalWeight = semanticWeight + lexicalWeight;

  return documents.map((document, index) => {
    const cosine = cosineSimilarity(queryEmbedding, document.embedding);
    const semanticScore = Math.max(0, Math.min(1, (cosine + 1) / 2));
    const rawLexical = rawLexicalScores[index];
    const lexicalScore = maximumLexicalScore > 0 ? rawLexical / maximumLexicalScore : 0;
    const score = (
      semanticScore * semanticWeight + lexicalScore * lexicalWeight
    ) / totalWeight;
    return { ...document, score, semanticScore, lexicalScore };
  }).sort((left, right) =>
    right.score - left.score ||
    right.lexicalScore - left.lexicalScore ||
    right.semanticScore - left.semanticScore ||
    left.id.localeCompare(right.id),
  ).slice(0, limit);
}
