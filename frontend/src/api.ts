import type { Adaptation, Article, Generation, Next, Quiz, Result, Stage, Topic, Verdict } from './types'

export class ApiError extends Error {
  stage?: string
  stages: Stage[]
  constructor(message: string, stage?: string, stages: Stage[] = []) {
    super(message)
    this.stage = stage
    this.stages = stages
  }
}

async function req<T>(path: string, init?: RequestInit): Promise<T> {
  let res: Response
  try {
    res = await fetch('/api' + path, {
      ...init,
      headers: init?.body ? { 'Content-Type': 'application/json' } : undefined,
    })
  } catch {
    throw new ApiError('Нет связи с сервером. Проверьте, что бэкенд запущен на :8080.', 'network')
  }
  if (!res.ok) {
    const body = await res.json().catch(() => ({}))
    throw new ApiError(body.error ?? `Ошибка ${res.status}`, body.stage, body.stages ?? [])
  }
  return res.json()
}

const q = encodeURIComponent
export const api = {
  topics: (refresh = false) => req<Topic[]>(`/topics?refresh=${refresh}`),
  materials: (title: string) => req<Article>(`/topics/materials?title=${q(title)}`),
  generate: (title: string, fail?: string) =>
    req<Generation>(`/topics/generate?title=${q(title)}${fail ? `&fail=${fail}` : ''}`, { method: 'POST' }),
  quizzes: (topic?: string) => req<Quiz[]>(`/quizzes${topic ? `?topic=${q(topic)}` : ''}`),
  quiz: (id: string) => req<Quiz>(`/quizzes/${id}`),
  editQuestion: (quizId: string, qid: string, patch: object) =>
    req<Quiz>(`/quizzes/${quizId}/questions/${qid}`, { method: 'PATCH', body: JSON.stringify(patch) }),
  deleteQuestion: (quizId: string, qid: string) => req<Quiz>(`/quizzes/${quizId}/questions/${qid}`, { method: 'DELETE' }),
  retryMedia: (quizId: string) => req<Quiz>(`/quizzes/${quizId}/retry-media`, { method: 'POST' }),
  start: (quizId: string) => req<Next>(`/quizzes/${quizId}/attempts`, { method: 'POST' }),
  next: (attemptId: string) => req<Next>(`/attempts/${attemptId}/next`),
  answer: (attemptId: string, questionId: string, choice: number) =>
    req<Verdict>(`/attempts/${attemptId}/answer`, { method: 'POST', body: JSON.stringify({ questionId, choice }) }),
  result: (attemptId: string) => req<Result>(`/attempts/${attemptId}/result`),
  adaptation: () => req<Adaptation>('/adaptation'),
  resetAdaptation: () => req<Adaptation>('/adaptation/reset', { method: 'POST' }),
}
