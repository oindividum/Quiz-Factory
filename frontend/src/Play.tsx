import { useEffect, useRef, useState } from 'react'
import { api } from './api'
import type { Next, Quiz, Result, Verdict } from './types'
import { ErrorBox, Loading, Meter, Sources } from './ui'

export function Play({ quiz, onExit, onAnswered }: { quiz: Quiz; onExit: () => void; onAnswered: () => void }) {
  const [state, setState] = useState<Next>()
  const [verdict, setVerdict] = useState<Verdict>()
  const [picked, setPicked] = useState<number>()
  const [result, setResult] = useState<Result>()
  const [error, setError] = useState<unknown>()
  const [imgBroken, setImgBroken] = useState(false)
  const started = useRef(false)

  const begin = () => {
    setError(undefined); setResult(undefined); setVerdict(undefined); setPicked(undefined); setState(undefined)
    api.start(quiz.id).then(setState, setError)
  }
  useEffect(() => {
    if (started.current) return
    started.current = true
    begin()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const answer = async (i: number) => {
    if (!state?.question || verdict) return
    setPicked(i)
    try {
      setVerdict(await api.answer(state.attemptId, state.question.id, i))
      onAnswered()
    } catch (e) { setError(e); setPicked(undefined) }
  }

  const advance = async () => {
    if (!state) return
    setError(undefined)
    try {
      const n = await api.next(state.attemptId)
      const r = n.finished ? await api.result(n.attemptId) : undefined
      setVerdict(undefined); setPicked(undefined); setImgBroken(false)
      setState(n); setResult(r)
    } catch (e) { setError(e) }
  }

  if (error != null && !state) return <ErrorBox error={error} onRetry={begin} />
  if (!state) return <Loading text="Готовим прохождение…" />

  if (result) {
    const pct = result.max ? result.score / result.max : 0
    return (
      <section className="play">
        <div className="card result">
          <h2>Результат: {result.score} из {result.max}</h2>
          <Meter value={pct} />
          <p className="muted">Очки: обычный вопрос — 1, «Угадай по картинке» — 2. Уровень игрока теперь {result.skill.toFixed(2)} — следующее прохождение подберёт вопросы под него.</p>
          <div className="row">
            <button className="btn" onClick={() => { started.current = true; begin() }}>Ещё раз</button>
            <button className="btn ghost" onClick={onExit}>К редактору</button>
          </div>
        </div>
        {result.review.map((r, i) => (
          <article key={r.questionId} className={'card review ' + (r.correct ? 'right' : 'wrong')}>
            <h4>{r.correct ? 'Верно' : 'Неверно'} · {i + 1}. {r.prompt}</h4>
            <p>Ваш ответ: <b>{r.yourAnswer}</b>{!r.correct && <> · правильно: <b>{r.rightAnswer}</b></>}</p>
            {r.editedSince && <p className="chip">вопрос изменён после вашего ответа</p>}
            <details><summary>Источники</summary><Sources items={r.sources} /></details>
          </article>
        ))}
      </section>
    )
  }

  const q = state.question!
  const done = state.answered + (verdict ? 1 : 0)
  return (
    <section className="play">
      <div className="row between">
        <button className="btn ghost" onClick={onExit}>← Выйти</button>
        <div className="grow">
          <div className="row between"><b>{quiz.title}</b><span>{done}/{state.total}</span></div>
          <Meter value={done / state.total} />
        </div>
      </div>
      <p className="muted skill">Уровень игрока: {state.skill.toFixed(2)} — следующий вопрос подбирается ближе к этому значению</p>

      <div className="card playcard">
        <span className="chip">{q.mechanic === 'IMAGE_GUESS' ? 'Угадай по картинке · 2 очка' : q.mechanic === 'TRUE_FALSE' ? 'Верно/неверно · 1 очко' : 'Выбор ответа · 1 очко'}</span>
        {q.imageUrl && (imgBroken
          ? <div className="error">Картинка не загрузилась <button className="btn" onClick={() => setImgBroken(false)}>Повторить</button></div>
          : <img className="hero" src={q.imageUrl} alt="Что на картинке?" onError={() => setImgBroken(true)} />)}
        <h2>{q.prompt}</h2>
        <div className={'options' + (q.mechanic === 'TRUE_FALSE' ? ' two' : '')}>
          {q.options.map((o, i) => {
            const cls = verdict ? (i === verdict.correctIndex ? ' right' : i === picked ? ' wrong' : '') : ''
            return <button key={i} className={'option' + cls} disabled={!!verdict} onClick={() => answer(i)}>{o}</button>
          })}
        </div>
        {error != null && <ErrorBox error={error} />}
        {verdict && (
          <div className={'verdict ' + (verdict.correct ? 'right' : 'wrong')} role="status">
            <h3>{verdict.correct ? `Верно! +${verdict.points}` : 'Неверно'}</h3>
            <p>{verdict.explanation}</p>
            <p className="muted">Сложность вопроса {verdict.questionDifficulty.toFixed(2)} · уровень игрока {verdict.skillBefore.toFixed(3)} → {verdict.skillAfter.toFixed(3)}</p>
            <details><summary>Источники</summary><Sources items={verdict.sources} /></details>
            <button className="btn" onClick={advance}>{done >= state.total ? 'Показать результат' : 'Дальше →'}</button>
          </div>
        )}
      </div>
    </section>
  )
}
