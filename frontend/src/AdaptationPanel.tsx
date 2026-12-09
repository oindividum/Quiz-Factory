import { useEffect, useState } from 'react'
import { api } from './api'
import { type Adaptation } from './types'
import { ErrorBox, Loading, Meter } from './ui'

const NAMES: Record<string, string> = { cloze: 'Пропущенное слово', tf: 'Правда или ложь', image: 'Угадай по картинке', year: 'Даты и годы', who: 'Кто есть кто' }

export function AdaptationPanel({ refreshKey }: { refreshKey: number }) {
  const [a, setA] = useState<Adaptation>()
  const [error, setError] = useState<unknown>()
  const load = () => { setError(undefined); api.adaptation().then(setA, setError) }
  useEffect(load, [refreshKey])

  const reset = async () => {
    if (!confirm('Сбросить параметры адаптации к начальным значениям?')) return
    try { setA(await api.resetAdaptation()) } catch (e) { setError(e) }
  }

  if (error != null) return <ErrorBox error={error} onRetry={load} />
  if (!a) return <Loading />
  const i = a.initial
  return (
    <section>
      <div className="toolbar">
        <div>
          <h2>Адаптация</h2>
          <p className="muted">Параметры хранятся в <code>backend/data/state.json</code>. Начальные значения показаны в скобках.</p>
        </div>
        <button className="btn danger" onClick={reset}>Сбросить параметры</button>
      </div>
      <div className="grid two">
        <div className="card">
          <h3>Игрок</h3>
          <p>Уровень: <b>{a.skill.toFixed(3)}</b> <small className="muted">(начально {i.skill})</small></p>
          <Meter value={a.skill} />
          <p className="muted">Растёт при верных ответах на сложные вопросы и падает при ошибках на лёгких (шаг {a.learningRate}). Следующий вопрос — тот, чья сложность ближе всего к уровню.</p>
        </div>
        <div className="card">
          <h3>Веса популярности</h3>
          <p>Охват просмотров: <b>{a.wViews.toFixed(2)}</b> <small className="muted">(начально {i.wViews})</small></p>
          <p>Всплеск (динамика): <b>{a.wTrend.toFixed(2)}</b> <small className="muted">(начально {i.wTrend})</small></p>
          <p className="muted">Каждый выбор темы сдвигает вес на 0,05 к тому фактору, по которому выбранная тема сильнее. Диапазон 0,2–0,8.</p>
        </div>
        <div className="card">
          <h3>Веса шаблонов квизов</h3>
          {Object.entries(a.templateWeights).map(([k, w]) => (
            <div key={k} className="wrow">
              <span>{NAMES[k]}</span>
              <Meter value={(w - 0.5) / 1} />
              <b>{w.toFixed(2)}</b>
            </div>
          ))}
          <p className="muted">Принят без правок: +0,05. Исправлен: −0,05. Удалён: −0,1 (диапазон 0,5–1,5, начально 1,0). Вес определяет число вопросов при следующем создании: round(6 × вес), от 3 до 9. Проверенные и исправленные вопросы при пересоздании не трогаются.</p>
        </div>
        <div className="card">
          <h3>Что изменило поведение</h3>
          {a.log.length === 0 && <p className="muted">Пока сигналов не было: выберите тему, пройдите квиз или отредактируйте вопрос.</p>}
          <ul className="log">{a.log.slice(0, 15).map((l, k) => <li key={k}>{l}</li>)}</ul>
        </div>
      </div>
    </section>
  )
}
