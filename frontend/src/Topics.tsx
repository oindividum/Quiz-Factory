import { useCallback, useEffect, useState } from 'react'
import { api } from './api'
import { KIND_LABEL } from './types'
import type { Article, Generation, Topic } from './types'
import { Empty, ErrorBox, Loading, Stages } from './ui'

const FAIL_OPTIONS = [
  ['', 'Без сбоев'],
  ['materials', 'Сбой: загрузка материалов'],
  ['year', 'Сбой: квиз «Даты и годы»'],
  ['media', 'Сбой: проверка картинок'],
]

// списки и статьи-некрологи для игры не подходят: уводим их в «Ещё темы», а не удаляем
const isSecondary = (t: Topic) =>
  /^Список\b/i.test(t.title) || /список/i.test(t.description ?? '') || /\(\d{4}\s*[–—-]\s*\d{4}\)/.test(t.description ?? '')

export function Topics({ onGenerated }: { onGenerated: (g: Generation) => void }) {
  const [topics, setTopics] = useState<Topic[]>()
  const [error, setError] = useState<unknown>()
  const [details, setDetails] = useState<string>()
  const [materialsOpen, setMaterialsOpen] = useState(false)
  const [article, setArticle] = useState<Article>()
  const [artError, setArtError] = useState<unknown>()
  const [busy, setBusy] = useState<string>()
  const [genError, setGenError] = useState<unknown>()
  const [lastGen, setLastGen] = useState<Generation>()
  const [fail, setFail] = useState('')
  const [failed, setFailed] = useState<Topic>()
  const [showAll, setShowAll] = useState(false)

  const load = useCallback((refresh = false) => {
    setTopics(undefined)
    setError(undefined)
    api.topics(refresh).then(setTopics, setError)
  }, [])
  useEffect(() => load(), [load])

  const toggleDetails = (t: Topic) => {
    setMaterialsOpen(false)
    setArticle(undefined)
    setArtError(undefined)
    setDetails(details === t.title ? undefined : t.title)
  }

  const showMaterials = (t: Topic) => {
    if (materialsOpen) return setMaterialsOpen(false)
    setMaterialsOpen(true)
    setArticle(undefined)
    setArtError(undefined)
    api.materials(t.title).then(setArticle, setArtError)
  }

  const generate = async (t: Topic, retry = false) => {
    setBusy(t.title)
    setGenError(undefined)
    setFailed(undefined)
    setLastGen(undefined)
    try {
      const g = await api.generate(t.title, retry ? undefined : fail || undefined)
      setLastGen(g)
      onGenerated(g)
      // веса факторов могли измениться (адаптация по выбору темы) — обновим баллы
      api.topics().then(setTopics, () => {})
    } catch (e) {
      setGenError(e)
      setFailed(t)
    } finally {
      setBusy(undefined)
    }
  }

  const main = topics?.filter((t) => !isSecondary(t)) ?? []
  const secondary = topics?.filter(isSecondary) ?? []
  const visible = showAll ? [...main, ...secondary] : main

  const row = (t: Topic, i: number) => (
    <article key={t.title} className="card topic">
      <div className="topic-main">
        <span className="rank">{i + 1}</span>
        <div className="thumb">{t.thumbnail ? <img src={t.thumbnail} alt="" loading="lazy" /> : null}</div>
        <div className="topic-info">
          <h3><a href={t.url} target="_blank" rel="noreferrer">{t.title}</a></h3>
          <p className="topic-desc muted" title={t.description}>{t.description ?? '—'}</p>
          <p className="topic-meta">
            <b>{t.views.toLocaleString('ru')}</b> просмотров
            {' · '}
            <span className={t.trend >= 3 ? 'hot' : ''}>×{t.trend.toFixed(1)} к среднему за неделю</span>
            {' · '}
            <button className="btn link" onClick={() => toggleDetails(t)} aria-expanded={details === t.title}>
              {details === t.title ? 'Свернуть' : 'Подробнее'}
            </button>
          </p>
        </div>
        <div className="topic-actions">
          <button className="btn" disabled={!!busy} onClick={() => generate(t)}>
            {busy === t.title ? 'Создаём…' : 'Создать 5 квизов'}
          </button>
          <small title="Балл популярности: взвешенная сумма просмотров и динамики, 0–100">балл {t.score.toFixed(0)}</small>
        </div>
      </div>
      {busy === t.title && <Loading text="Читаем статью, собираем вопросы, проверяем картинки…" />}
      {details === t.title && (
        <div className="panel">
          <h4>Что будет создано</h4>
          <div className="templates">
            {Object.keys(KIND_LABEL).map((k) => <span key={k} className="chip">{KIND_LABEL[k]}</span>)}
          </div>
          <h4>Почему популярна</h4>
          <p>{t.why}</p>
          <p className="muted"><small>Источник: {t.source}</small></p>
          <p><button className="btn link" onClick={() => showMaterials(t)}>{materialsOpen ? 'Скрыть материалы' : 'Показать материалы статьи'}</button></p>
          {materialsOpen && (
            <div className="materials">
              {!article && !artError && <Loading text="Загружаем материалы…" />}
              {artError != null && <ErrorBox error={artError} onRetry={() => showMaterials(t)} />}
              {article && (
                <>
                  <p><a href={article.permalink} target="_blank" rel="noreferrer">Фиксированная версия статьи</a></p>
                  <h4>Факты ({article.sentences.length})</h4>
                  <ul>{article.sentences.slice(0, 6).map((s, k) => <li key={k}>{s}</li>)}</ul>
                  <h4>Связанные страницы ({article.pages.length})</h4>
                  <div className="chips">
                    {article.pages.slice(0, 12).map((p) => (
                      <a key={p.title} className="chip" href={p.url} target="_blank" rel="noreferrer" title={p.description}>
                        {p.title}
                      </a>
                    ))}
                  </div>
                </>
              )}
            </div>
          )}
        </div>
      )}
    </article>
  )

  return (
    <section>
      <div className="toolbar">
        <div>
          <h2>Популярные темы</h2>
          <p className="muted">Самые читаемые статьи ru.wikipedia за вчера (данные Википедии, CC BY-SA). Выберите тему — получите 5 квизов.</p>
        </div>
        <button className="btn ghost" onClick={() => load(true)}>Обновить</button>
      </div>

      <details className="devtools">
        <summary>Режим проверки</summary>
        <div className="row">
          <label className="row" style={{ margin: 0 }}>
            Имитация сбоя при следующем создании:
            <select value={fail} onChange={(e) => setFail(e.target.value)} aria-label="Имитация сбоя">
              {FAIL_OPTIONS.map(([v, l]) => <option key={v} value={v}>{l}</option>)}
            </select>
          </label>
        </div>
      </details>

      {genError != null && <ErrorBox error={genError} onRetry={() => failed && generate(failed, true)} retryLabel="Повторить создание" />}
      {lastGen && (
        <div className={lastGen.ok ? 'notice ok' : 'error'}>
          <strong>{lastGen.ok ? 'Квизы созданы' : 'Часть этапов не завершилась'} — «{lastGen.topic.title}»</strong>
          <Stages stages={lastGen.stages} />
          {!lastGen.ok && <button className="btn" onClick={() => generate(lastGen.topic, true)}>Повторить создание</button>}
          {lastGen.ok && <p>Перейдите во вкладку «Редактор», чтобы проверить вопросы.</p>}
        </div>
      )}

      {error != null && <ErrorBox error={error} onRetry={() => load(true)} />}
      {!topics && !error && <Loading text="Загружаем популярные темы и считаем динамику просмотров…" />}
      {topics?.length === 0 && <Empty title="Тем не нашлось" hint="Попробуйте обновить список позже." />}

      <div className="topics">{visible.map(row)}</div>
      {secondary.length > 0 && (
        <p className="more">
          <button className="btn ghost" onClick={() => setShowAll(!showAll)}>
            {showAll ? 'Скрыть списки и некрологи' : `Ещё ${secondary.length}: списки и некрологи`}
          </button>
        </p>
      )}
    </section>
  )
}
