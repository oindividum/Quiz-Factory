import type { Material, Stage } from './types'
import { ApiError } from './api'

export function Loading({ text = 'Загрузка…' }: { text?: string }) {
  return (
    <div className="state" role="status">
      <div className="spinner" />
      <p>{text}</p>
    </div>
  )
}

export function Empty({ title, hint }: { title: string; hint?: string }) {
  return (
    <div className="state empty">
      <h3>{title}</h3>
      {hint && <p>{hint}</p>}
    </div>
  )
}

export function ErrorBox({ error, onRetry, retryLabel = 'Повторить' }: { error: unknown; onRetry?: () => void; retryLabel?: string }) {
  const e = error instanceof ApiError ? error : new ApiError(String(error))
  return (
    <div className="error" role="alert">
      <strong>{e.stage ? `Этап «${e.stage}» не завершён` : 'Ошибка'}</strong>
      <p>{e.message}</p>
      {e.stages.length > 0 && <Stages stages={e.stages} />}
      {onRetry && <button className="btn" onClick={onRetry}>{retryLabel}</button>}
    </div>
  )
}

export function Stages({ stages }: { stages: Stage[] }) {
  const status = { OK: 'Готово', FAILED: 'Ошибка', SKIPPED: 'Пропущено' }
  return (
    <ol className="stages">
      {stages.map((s) => (
        <li key={s.name} className={s.status.toLowerCase()}>
          <b>{s.name}</b> · {status[s.status]}
          {s.message && <span> — {s.message}</span>}
        </li>
      ))}
    </ol>
  )
}

export function Sources({ items }: { items: Material[] }) {
  if (!items.length) return <p className="muted">Источники не привязаны.</p>
  return (
    <ul className="sources">
      {items.map((m) => (
        <li key={m.id}>
          <span className="chip">{m.type === 'IMAGE' ? 'изображение' : 'текст'}</span>{' '}
          <a href={m.url} target="_blank" rel="noreferrer">{m.title}</a>
          <blockquote>{m.text}</blockquote>
          {m.license && <small className="muted">Лицензия: {m.license}</small>}
        </li>
      ))}
    </ul>
  )
}

export function Meter({ value, label }: { value: number; label?: string }) {
  return (
    <div className="meter" title={label}>
      <div style={{ width: `${Math.round(Math.max(0, Math.min(1, value)) * 100)}%` }} />
    </div>
  )
}
