import { useEffect, useState } from 'react'
import { API_URL, RELEASES_URL } from './config.js'

// Fetches the newest GitHub Release and picks the .exe and .apk assets.
// If the request fails, or an asset is missing, buttons fall back to the /releases/latest page.
export function useLatestRelease() {
  const [state, setState] = useState({
    loading: true,
    version: '',
    exe: RELEASES_URL,
    apk: RELEASES_URL,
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
          exe: exe ? exe.browser_download_url : RELEASES_URL,
          apk: apk ? apk.browser_download_url : RELEASES_URL,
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
