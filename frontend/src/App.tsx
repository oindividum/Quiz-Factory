import { useState } from 'react'
import { AdaptationPanel } from './AdaptationPanel'
import { Editor } from './Editor'
import { Play } from './Play'
import { Topics } from './Topics'
import type { Quiz } from './types'
import './App.css'

type View = 'topics' | 'editor' | 'adaptation'

export default function App() {
  const [view, setView] = useState<View>('topics')
  const [playing, setPlaying] = useState<Quiz>()
  const [editorKey, setEditorKey] = useState(0)
  const [adaptKey, setAdaptKey] = useState(0)
  const bumpAdapt = () => setAdaptKey((k) => k + 1)

  const go = (v: View) => { setPlaying(undefined); setView(v) }
  const tabs: [View, string][] = [['topics', 'Темы'], ['editor', 'Редактор'], ['adaptation', 'Адаптация']]

  return (
    <div className="app">
      <header>
        <div className="logo">Фабрика квизов</div>
        <nav>
          {tabs.map(([v, label]) => (
            <button key={v} className={!playing && view === v ? 'on' : ''} onClick={() => go(v)}>{label}</button>
          ))}
        </nav>
      </header>
      <main>
        {playing && (
          <Play quiz={playing} onAnswered={bumpAdapt} onExit={() => { setPlaying(undefined); setEditorKey((k) => k + 1); setView('editor') }} />
        )}
        {/* вкладка тем скрывается, а не размонтируется: список и результаты создания не пропадают */}
        <div hidden={!!playing || view !== 'topics'}><Topics onGenerated={() => { setEditorKey((k) => k + 1); bumpAdapt() }} /></div>
        {!playing && view === 'editor' && <Editor refreshKey={editorKey} onPlay={setPlaying} />}
        {!playing && view === 'adaptation' && <AdaptationPanel refreshKey={adaptKey} />}
      </main>
      <footer>Данные: Википедия и Wikimedia (CC BY-SA). Реальная публикация не выполняется.</footer>
    </div>
  )
}
