import { useCallback, useEffect, useState } from 'react'
import { api } from './api'
import { MECH_LABEL, STATUS_LABEL, type Question, type Quiz } from './types'
import { Empty, ErrorBox, Loading, Meter, Sources } from './ui'

export function Editor({ onPlay, refreshKey }: { onPlay: (q: Quiz) => void; refreshKey: number }) {
  const [quizzes, setQuizzes] = useState<Quiz[]>()
  const [error, setError] = useState<unknown>()
  const [topic, setTopic] = useState<string>()
  const [activeId, setActiveId] = useState<string>()

  const load = useCallback(() => {
    setError(undefined)
    api.quizzes().then((qs) => {
      setQuizzes(qs)
      setTopic((t) => (t && qs.some((q) => q.topic === t) ? t : qs[qs.length - 1]?.topic))
    }, setError)
  }, [])
  useEffect(() => load(), [load, refreshKey])

  const replace = (q: Quiz) => setQuizzes((all) => all?.map((x) => (x.id === q.id ? q : x)))

  if (error != null) return <ErrorBox error={error} onRetry={load} />
  if (!quizzes) return <Loading text="Загружаем квизы…" />
  if (!quizzes.length) return <Empty title="Квизов пока нет" hint="Выберите тему на вкладке «Темы» и нажмите «Создать 5 квизов»." />

  const topics = [...new Set(quizzes.map((q) => q.topic))]
  const list = quizzes.filter((q) => q.topic === topic)
  const active = list.find((q) => q.id === activeId) ?? list[0]

  return (
    <section>
      <div className="toolbar">
        <div>
          <h2>Редактор</h2>
          <p className="muted">Квиз становится «готовым к публикации», когда проверены все вопросы и доступны все картинки.</p>
        </div>
        <select value={topic} onChange={(e) => { setTopic(e.target.value); setActiveId(undefined) }} aria-label="Тема">
          {topics.map((t) => <option key={t}>{t}</option>)}
        </select>
      </div>

      <div className="tabs" role="tablist">
        {list.map((q) => {
          const done = q.questions.filter((x) => x.verified).length
          return (
            <button key={q.id} role="tab" aria-selected={q.id === active?.id} className={'tab' + (q.id === active?.id ? ' on' : '')} onClick={() => setActiveId(q.id)}>
              <span>{q.title.split(':')[0]}</span>
              <span className={`badge ${q.status.toLowerCase()}`}>{STATUS_LABEL[q.status]}</span>
              <small>{done}/{q.questions.length} проверено</small>
            </button>
          )
        })}
      </div>

      {active && <QuizPanel key={active.id} quiz={active} onChange={replace} onPlay={onPlay} />}
    </section>
  )
}

function QuizPanel({ quiz, onChange, onPlay }: { quiz: Quiz; onChange: (q: Quiz) => void; onPlay: (q: Quiz) => void }) {
  const [mediaErr, setMediaErr] = useState<unknown>()
  const failed = quiz.questions.filter((q) => q.mediaStatus === 'FAILED').length
  const retry = async () => {
    setMediaErr(undefined)
    try { onChange(await api.retryMedia(quiz.id)) } catch (e) { setMediaErr(e); api.quiz(quiz.id).then(onChange) }
  }
  return (
    <div>
      <div className="card quizhead">
        <div className="row between">
          <div>
            <h3>{quiz.title}</h3>
            <p className="muted">{quiz.description} · механика: {MECH_LABEL[quiz.mechanic]}</p>
          </div>
          <div className="row">
            <span className={`badge ${quiz.status.toLowerCase()}`}>{STATUS_LABEL[quiz.status]}</span>
            <button className="btn" onClick={() => onPlay(quiz)} disabled={!quiz.questions.length}>Пройти</button>
          </div>
        </div>
        <details>
          <summary>Как созданы вопросы (путь от темы до вопросов)</summary>
          <p>{quiz.generationNote}</p>
        </details>
        {failed > 0 && (
          <div className="error">
            <strong>Не загрузились картинки: {failed}</strong>
            <p>Такие вопросы пропускаются при прохождении и блокируют готовность.</p>
            {mediaErr != null && <p>{(mediaErr as Error).message}</p>}
            <button className="btn" onClick={retry}>Повторить проверку картинок</button>
          </div>
        )}
      </div>
      {quiz.questions.length === 0 && <Empty title="Вопросов не осталось" hint="Создайте квизы для темы ещё раз — удалённые вопросы повторно не появятся." />}
      {quiz.questions.map((q, i) => <QuestionCard key={q.id + q.version} n={i + 1} quiz={quiz} q={q} onChange={onChange} />)}
    </div>
  )
}

function QuestionCard({ n, quiz, q, onChange }: { n: number; quiz: Quiz; q: Question; onChange: (q: Quiz) => void }) {
  const [prompt, setPrompt] = useState(q.prompt)
  const [options, setOptions] = useState(q.options)
  const [correct, setCorrect] = useState(q.correct)
  const [explanation, setExplanation] = useState(q.explanation)
  const [busy, setBusy] = useState(false)
  const [err, setErr] = useState<unknown>()
  const [imgBroken, setImgBroken] = useState(false)
  const dirty = prompt !== q.prompt || explanation !== q.explanation || correct !== q.correct || options.join('\n') !== q.options.join('\n')
  const sources = quiz.materials.filter((m) => q.sourceIds.includes(m.id))
  const fixed = q.mechanic === 'TRUE_FALSE'

  const run = async (fn: () => Promise<Quiz>) => {
    setBusy(true); setErr(undefined)
    try { onChange(await fn()) } catch (e) { setErr(e) } finally { setBusy(false) }
  }

  return (
    <article className={'card question' + (q.verified ? ' verified' : '')}>
      <div className="row between">
        <h4>Вопрос {n}</h4>
        <div className="chips">
          {q.verified ? <span className="badge ready">проверен</span> : <span className="badge draft">не проверен</span>}
          {q.edited && <span className="chip">изменён редактором</span>}
          <span className="chip" title="Априорная сложность / доля верных ответов игроков">
            сложность {q.difficulty.toFixed(2)}{q.answered > 0 && ` · игроки: ${q.correctAnswers}/${q.answered}`}
          </span>
        </div>
      </div>

      {q.imageUrl && (
        <div className="media">
          {q.mediaStatus === 'FAILED' || imgBroken
            ? <div className="error">Картинка не загрузилась. {q.mediaError}</div>
            : <img src={q.imageUrl} alt="Иллюстрация вопроса" onError={() => setImgBroken(true)} />}
        </div>
      )}

      <label>Текст вопроса<textarea value={prompt} onChange={(e) => setPrompt(e.target.value)} rows={3} /></label>
      <fieldset>
        <legend>Варианты ответа (отметьте правильный)</legend>
        {options.map((o, i) => (
          <div className="opt" key={i}>
            <input type="radio" name={`c-${q.id}`} checked={correct === i} onChange={() => setCorrect(i)} aria-label={`Правильный: вариант ${i + 1}`} />
            <input value={o} disabled={fixed} onChange={(e) => setOptions(options.map((x, k) => (k === i ? e.target.value : x)))} />
          </div>
        ))}
      </fieldset>
      <label>Пояснение<textarea value={explanation} onChange={(e) => setExplanation(e.target.value)} rows={2} /></label>

      <details open={!q.verified}>
        <summary>Источники вопроса ({sources.length})</summary>
        <Sources items={sources} />
      </details>

      {err != null && <ErrorBox error={err} />}
      <div className="row">
        <button className="btn" disabled={!dirty || busy} onClick={() => run(() => api.editQuestion(quiz.id, q.id, { prompt, options, correct, explanation }))}>Сохранить правки</button>
        <button className={'btn ' + (q.verified ? 'ghost' : 'good')} disabled={busy || dirty} title={dirty ? 'Сначала сохраните правки' : ''}
          onClick={() => run(() => api.editQuestion(quiz.id, q.id, { verified: !q.verified }))}>
          {q.verified ? 'Снять отметку' : 'Факт проверен'}
        </button>
        <button className="btn danger" disabled={busy} onClick={() => confirm('Удалить вопрос? Он не появится при повторном создании.') && run(() => api.deleteQuestion(quiz.id, q.id))}>Удалить</button>
      </div>
      <Meter value={q.difficulty} label="сложность" />
    </article>
  )
}
