import { useEffect, useState } from 'react'
import { API_URL, DIRECT_APK_URL, DIRECT_EXE_URL } from './config.js'

// Fetches the newest GitHub Release and picks the .exe and .apk assets.
// If the request fails, or an asset is missing, buttons fall back to direct /releases/latest/download URLs.
export function useLatestRelease() {
  const [state, setState] = useState({
    loading: true,
    version: '',
    exe: DIRECT_EXE_URL,
    apk: DIRECT_APK_URL,
    exact: false,
  })

  useEffect(() => {
    let cancelled = false
    const controller = new AbortController()
    fetch(API_URL, { headers: { Accept: 'application/vnd.github+json' }, signal: controller.signal })
      .then((r) => {
        if (!r.ok) throw new Error('HTTP ' + r.status)
        return r.json()
      })
      .then((data) => {
        if (cancelled) return
        const assets = Array.isArray(data.assets) ? data.assets : []
        const exe = assets.find((a) => /\.exe$/i.test(a.name))
        const apk = assets.find((a) => /\.apk$/i.test(a.name))
        setState({
          loading: false,
          version: data.tag_name || '',
          exe: exe ? exe.browser_download_url : DIRECT_EXE_URL,
          apk: apk ? apk.browser_download_url : DIRECT_APK_URL,
          exact: Boolean(exe && apk),
        })
      })
      .catch(() => {
        if (!cancelled) setState((s) => ({ ...s, loading: false }))
      })
    return () => {
      cancelled = true
      controller.abort()
    }
  }, [])

  return state
}
