export type Topic = {
  title: string; url: string; description?: string; thumbnail?: string
  views: number; rank: number; trend: number; weeklyAvg: number; date: string
  score: number; why: string; source: string
}

export type Material = {
  id: string; type: 'TEXT' | 'IMAGE'; title: string; text: string; url: string; imageUrl?: string; license?: string
}

export type Question = {
  id: string; mechanic: 'CHOICE' | 'TRUE_FALSE' | 'IMAGE_GUESS'; template: string; prompt: string
  imageUrl?: string; mediaStatus: 'OK' | 'FAILED' | 'NONE'; mediaError?: string
  options: string[]; correct: number; explanation: string; difficulty: number
  answered: number; correctAnswers: number; sourceIds: string[]; verified: boolean; edited: boolean; version: number
}

export type Quiz = {
  id: string; topic: string; kind: string; title: string; description: string; mechanic: string
  updatedAt: string; questions: Question[]; materials: Material[]; generationNote: string
  status: 'DRAFT' | 'IN_REVIEW' | 'READY'
}

export type Stage = { name: string; status: 'OK' | 'FAILED' | 'SKIPPED'; message?: string }
export type Generation = { topic: Topic; quizzes: Quiz[]; stages: Stage[]; ok: boolean }

export type Article = {
  title: string; url: string; permalink: string; sentences: string[]
  pages: { title: string; description?: string; thumb?: string; url: string }[]
}

export type Adaptation = {
  skill: number; learningRate: number; wViews: number; wTrend: number
  templateWeights: Record<string, number>; log: string[]
  initial: { skill: number; wViews: number; wTrend: number; templateWeight: number }
}

export type PlayQuestion = { id: string; mechanic: Question['mechanic']; prompt: string; imageUrl?: string; options: string[]; points: number }
export type Next = { question: PlayQuestion | null; answered: number; total: number; skill: number; finished: boolean; attemptId: string }
export type Verdict = {
  correct: boolean; correctIndex: number; explanation: string; points: number; sources: Material[]
  skillBefore: number; skillAfter: number; questionDifficulty: number
}
export type Review = {
  questionId: string; prompt: string; yourAnswer: string; rightAnswer: string; correct: boolean; points: number
  editedSince: boolean; sources: Material[]
}
export type Result = { score: number; max: number; review: Review[]; skill: number }

export const KIND_LABEL: Record<string, string> = { cloze: 'Пропущенное слово', tf: 'Правда или ложь', image: 'Угадай по картинке', year: 'Даты и годы', who: 'Кто есть кто' }
export const STATUS_LABEL: Record<Quiz['status'], string> = { DRAFT: 'Черновик', IN_REVIEW: 'На проверке', READY: 'Готов к публикации' }
export const MECH_LABEL: Record<string, string> = { CHOICE: 'Выбор ответа', TRUE_FALSE: 'Верно/неверно', IMAGE_GUESS: 'Угадай по картинке' }
