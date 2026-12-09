import { useLatestRelease } from './useLatestRelease.js'
import { REPO_URL, RELEASES_URL } from './config.js'

const FEATURES = [
  { title: 'Urdu + English', body: 'Speak naturally in Urdu, English or mixed Roman Urdu. Jarvis answers in the language you used.' },
  { title: 'Controls your Windows PC', body: 'Open and close apps, change volume and brightness, find files and run power actions. Risky actions ask for a spoken yes first.' },
  { title: 'Controls your Android phone', body: 'Call, text, read WhatsApp messages aloud, reply by voice, and swipe through Instagram Reels hands-free.' },
  { title: 'Voice-to-Live-App builder', body: 'Say "Mujhe ek Health Management System chahiye" and Jarvis plans, codes, fixes build errors and deploys a live website.' },
  { title: 'Phone and PC work together', body: 'On the same Wi-Fi, speak on one device and act on the other. No cloud server, no monthly cost.' },
  { title: 'Private and free', body: 'Bring your own free Gemini key. Settings and history stay on your devices, with the key encrypted.' },
]

const WINDOWS_STEPS = [
  'Download and run VoiceAssistantSetup.exe. If Windows SmartScreen warns you, choose More info, then Run anyway.',
  'Get a free Gemini API key at aistudio.google.com/apikey and paste it into the Jarvis setup window.',
  'Wait for the one-time speech model download on first launch (about 500 MB).',
  'Say "Jarvis, Chrome kholo" or click the floating orb and speak.',
  'To build apps by voice, install Node.js 18 or newer and use Settings, then One-click CLI login for Surge or Vercel.',
]

const ANDROID_STEPS = [
  'Download app-release.apk and open it. Allow installs from your browser or file manager if Android asks.',
  'Grant microphone, contacts, calls, SMS and notification permissions when the wizard asks.',
  'On Android 13 and newer: open App info, tap the three-dot menu, choose Allow restricted settings.',
  'Enable Accessibility: Settings, Accessibility, Installed apps, Voice Jarvis, switch on. This lets Jarvis tap buttons and scroll for you.',
  'Enable Notification access and Display over other apps so Jarvis can read WhatsApp and show the orb.',
  'Paste your free Gemini API key, choose Urdu or English, and tap Save and start. Tap the orb to talk.',
  'Optional: enter the 6-character pairing code from the Windows app to link your phone and PC on the same Wi-Fi.',
]

function Spinner() {
  return <span className="inline-block h-3 w-3 animate-spin rounded-full border-2 border-white/40 border-t-white" aria-hidden="true" />
}

function DownloadButton({ href, label, sub, loading, primary }) {
  const base = 'group flex flex-1 flex-col items-center justify-center rounded-2xl px-6 py-4 text-center font-semibold transition focus:outline-none focus:ring-2 focus:ring-cyan-300'
  const tone = primary
    ? 'bg-cyan-500 text-slate-950 hover:bg-cyan-400'
    : 'bg-white/10 text-white ring-1 ring-white/20 hover:bg-white/20'
  return (
    <a href={href} className={base + ' ' + tone} rel="noopener">
      <span className="flex items-center gap-2 text-base sm:text-lg">
        {loading ? <Spinner /> : null}
        {label}
      </span>
      <span className="mt-1 text-xs font-normal opacity-80">{sub}</span>
    </a>
  )
}

function StepList({ title, steps }) {
  return (
    <div className="rounded-2xl bg-white/5 p-6 ring-1 ring-white/10">
      <h3 className="text-xl font-semibold text-white">{title}</h3>
      <ol className="mt-4 space-y-3">
        {steps.map((s, i) => (
          <li key={i} className="flex gap-3">
            <span className="mt-0.5 flex h-6 w-6 flex-none items-center justify-center rounded-full bg-cyan-500/20 text-sm font-semibold text-cyan-300">{i + 1}</span>
            <span className="text-slate-300">{s}</span>
          </li>
        ))}
      </ol>
    </div>
  )
}

export default function App() {
  const rel = useLatestRelease()
  const sub = rel.version ? 'Latest: ' + rel.version : rel.loading ? 'Checking latest release…' : 'See all releases on GitHub'

  return (
    <div className="min-h-screen">
      <header className="mx-auto flex max-w-6xl items-center justify-between px-6 py-5">
        <span className="flex items-center gap-2 text-lg font-bold text-white">
          <span className="inline-block h-4 w-4 rounded-full bg-cyan-400 shadow-[0_0_16px_4px_rgba(34,211,238,0.6)]" />
          Voice Jarvis
        </span>
        <nav className="flex gap-5 text-sm text-slate-400">
          <a className="hover:text-white" href="#features">Features</a>
          <a className="hover:text-white" href="#setup">Setup</a>
          <a className="hover:text-white" href={REPO_URL} rel="noopener">GitHub</a>
        </nav>
      </header>

      <main>
        <section className="mx-auto max-w-4xl px-6 pb-20 pt-14 text-center">
          <div className="mx-auto mb-8 h-24 w-24 rounded-full bg-gradient-to-br from-cyan-300 to-blue-600 shadow-[0_0_80px_20px_rgba(34,211,238,0.35)]" />
          <h1 className="text-4xl font-extrabold tracking-tight text-white sm:text-6xl">
            Your voice-only AI assistant for PC and phone
          </h1>
          <p className="mx-auto mt-6 max-w-2xl text-lg text-slate-400">
            Talk in Urdu or English. Control Windows and Android hands-free, and turn an idea into a live website just by describing it. Free to use with your own Gemini key.
          </p>
          <div id="download" className="mx-auto mt-10 flex max-w-2xl flex-col gap-4 sm:flex-row">
            <DownloadButton primary href={rel.exe} loading={rel.loading} label="Download for Windows (.exe)" sub={sub} />
            <DownloadButton href={rel.apk} loading={rel.loading} label="Download for Android (.apk)" sub={sub} />
          </div>
          <p className="mt-4 text-sm text-slate-500">
            Windows 10/11 · Android 10 to 15 ·{' '}
            <a className="underline hover:text-slate-300" href={RELEASES_URL} rel="noopener">All releases</a>
          </p>
        </section>

        <section id="features" className="mx-auto max-w-6xl px-6 py-16">
          <h2 className="text-center text-3xl font-bold text-white">What it can do</h2>
          <div className="mt-10 grid gap-5 sm:grid-cols-2 lg:grid-cols-3">
            {FEATURES.map((f) => (
              <div key={f.title} className="rounded-2xl bg-white/5 p-6 ring-1 ring-white/10">
                <h3 className="text-lg font-semibold text-white">{f.title}</h3>
                <p className="mt-2 text-slate-400">{f.body}</p>
              </div>
            ))}
          </div>
        </section>

        <section id="setup" className="mx-auto max-w-6xl px-6 py-16">
          <h2 className="text-center text-3xl font-bold text-white">Quick setup</h2>
          <p className="mx-auto mt-3 max-w-2xl text-center text-slate-400">
            You need a free Gemini API key from{' '}
            <a className="underline hover:text-white" href="https://aistudio.google.com/apikey" rel="noopener">aistudio.google.com/apikey</a>
            . It is stored encrypted on your own device.
          </p>
          <div className="mt-10 grid gap-6 lg:grid-cols-2">
            <StepList title="Windows 10/11" steps={WINDOWS_STEPS} />
            <StepList title="Android 10 to 15+" steps={ANDROID_STEPS} />
          </div>
        </section>
      </main>

      <footer className="border-t border-white/10 px-6 py-8 text-center text-sm text-slate-500">
        Voice Jarvis is open source.{' '}
        <a className="underline hover:text-slate-300" href={REPO_URL} rel="noopener">View on GitHub</a>
      </footer>
    </div>
  )
}
