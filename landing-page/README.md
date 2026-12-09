# Landing page

1. Edit `src/config.js` and replace `YOUR_GITHUB_USERNAME` with your GitHub username.
2. `npm install && npm run dev` to preview, `npm run build` to produce `dist/`.
3. Deploy to Vercel: import the repo, set **Root Directory** to `landing-page`. Framework preset: Vite.

The download buttons call the GitHub Releases API for the newest `.exe` and `.apk`. If the call fails (rate limit, no release yet, wrong username) they link to `/releases/latest`.
