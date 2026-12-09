"""Autonomous build-and-deploy engine: Plan -> Scaffold -> Code -> Self-heal build -> Deploy."""
import os, re, shutil, subprocess, sys, time, secrets
from pathlib import Path
from pydantic import BaseModel
from . import llm, storage

CODER_DELAY = 4  # seconds between Gemini calls so free keys avoid 429
MAX_FIX_RETRIES = 5


def resource_dir() -> Path:
    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent.parent))


class FileSpec(BaseModel):
    path: str
    purpose: str


class Plan(BaseModel):
    app_name: str
    summary: str
    files: list[FileSpec]


class CodeFile(BaseModel):
    content: str


class FileFix(BaseModel):
    path: str
    content: str


class FixSet(BaseModel):
    files: list[FileFix]


def slugify(s: str) -> str:
    return re.sub(r"[^a-z0-9]+", "-", s.lower()).strip("-")[:30] or "app"


def run(cmd: str, cwd: Path, timeout=900):
    p = subprocess.run(
        cmd,
        cwd=str(cwd),
        shell=True,
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=timeout,
        creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0),
    )
    return p.returncode, (p.stdout or "") + "\n" + (p.stderr or "")


def safe_rel(path: str) -> str:
    p = path.replace("\\", "/").lstrip("/")
    if ".." in p.split("/") or not p.startswith("src/"):
        raise ValueError("unsafe path " + path)
    return p


def write(project: Path, rel: str, content: str):
    rel = safe_rel(rel)
    f = project / rel
    f.parent.mkdir(parents=True, exist_ok=True)
    f.write_text(content, encoding="utf-8")


def plan(idea: str) -> Plan:
    prompt = f"""Design a React 18 + Vite + Tailwind CSS 3 single-page web app for: {idea}
Rules: all files under src/. Entry src/main.jsx already exists and renders <App/> from './App.jsx' and imports './index.css' -- do not list those two except src/App.jsx.
Always list src/App.jsx. Pre-installed libraries ONLY: react, react-dom, react-router-dom, lucide-react, recharts. Persist data with localStorage (no backend).
Use 6 to 12 files: components, pages, hooks, utils, data. Use .jsx for files with JSX. Return the plan."""
    return llm.generate(prompt, schema=Plan, temperature=0.4)


def scaffold(p: Plan) -> Path:
    root = Path(storage.get_setting("projects_dir") or (Path(os.path.expanduser("~")) / "VoiceJarvisProjects"))
    root.mkdir(parents=True, exist_ok=True)
    project = root / f"{slugify(p.app_name)}-{int(time.time()) % 100000}"
    shutil.copytree(resource_dir() / "starter-template", project, ignore=shutil.ignore_patterns("node_modules", "dist"))
    code, out = run("npm install --no-audit --no-fund", project)
    if code != 0:
        raise RuntimeError("npm install failed:\n" + out[-1500:])
    return project


def code_all(p: Plan, project: Path, progress):
    done = {}
    listing = "\n".join(f"- {f.path}: {f.purpose}" for f in p.files)
    for i, f in enumerate(p.files, 1):
        progress(f"Writing file {i} of {len(p.files)}")
        ctx = "\n\n".join(f"// {k}\n{v[:1500]}" for k, v in done.items())
        prompt = f"""App: {p.app_name} -- {p.summary}
All planned files:\n{listing}
Already written (truncated):\n{ctx or '(none)'}
Write the COMPLETE, working, production-quality code for {f.path} ({f.purpose}).
Use ES module imports with correct relative paths and file extensions for local imports, Tailwind classes for styling, default export for components.
No placeholders, no TODO, no markdown fences. Return JSON with the whole file in "content"."""
        out = llm.generate(prompt, schema=CodeFile, temperature=0.3)
        write(project, f.path, out.content)
        done[f.path] = out.content
        time.sleep(CODER_DELAY)


def read_sources(project: Path, limit=60000) -> str:
    chunks, total = [], 0
    for f in sorted((project / "src").rglob("*")):
        if f.is_file() and f.suffix in (".js", ".jsx", ".css", ".json"):
            t = f.read_text(encoding="utf-8", errors="replace")
            total += len(t)
            if total > limit:
                break
            chunks.append(f"=== {f.relative_to(project).as_posix()} ===\n{t}")
    return "\n\n".join(chunks)


def build_with_healing(project: Path, progress) -> bool:
    for attempt in range(MAX_FIX_RETRIES + 1):
        progress("Building project" if attempt == 0 else f"Fixing errors, attempt {attempt}")
        code, out = run("npm run build", project)
        if code == 0:
            return True
        if attempt == MAX_FIX_RETRIES:
            break
        prompt = f"""`npm run build` failed (Vite + React + Tailwind 3). Fix the errors.
BUILD OUTPUT:\n{out[-4000:]}\n\nSOURCE FILES:\n{read_sources(project)}
Return JSON {{"files":[{{"path":"src/...","content":"<complete corrected file>"}}]}} containing ONLY files you changed or must create (all under src/). Do not add npm packages beyond react, react-dom, react-router-dom, lucide-react, recharts."""
        fixes = llm.generate(prompt, schema=FixSet, temperature=0.2)
        for fx in fixes.files:
            try:
                write(project, fx.path, fx.content)
            except ValueError:
                pass
        time.sleep(CODER_DELAY)
    return False


URL_RE = re.compile(r"https://[^\s\"'<>]+")


def deploy(project: Path, p: Plan) -> str:
    provider = storage.get_setting("deploy_provider", "surge")
    dist = project / "dist"
    if provider == "vercel":
        code, out = run("npx --yes vercel --prod --yes", project, timeout=600)
        urls = [u for u in URL_RE.findall(out) if "vercel.app" in u]
    else:
        shutil.copyfile(dist / "index.html", dist / "200.html")  # SPA fallback for surge
        domain = f"{slugify(p.app_name)}-{secrets.token_hex(3)}.surge.sh"
        code, out = run(f"npx --yes surge ./dist {domain}", project, timeout=600)
        urls = [f"https://{domain}"] if code == 0 else []
    if code != 0 or not urls:
        raise RuntimeError("Deploy failed (are you logged in? Use Settings > Log in to Surge/Vercel).\n" + out[-800:])
    return urls[-1]


def login_helper(provider: str):
    """Opens a visible console so the user can complete the one-time CLI login."""
    cmd = "npx --yes vercel login" if provider == "vercel" else "npx --yes surge login"
    subprocess.Popen(f'start "Login" cmd /k {cmd}', shell=True)


def build_and_deploy(idea: str, progress, open_url) -> str:
    if not shutil.which("node") or not shutil.which("npm"):
        raise RuntimeError("Node.js 18+ is not installed. Please install it from https://nodejs.org")
    progress("Planning the architecture")
    p = plan(idea)
    progress(f"Creating project {p.app_name}")
    project = scaffold(p)
    code_all(p, project, progress)
    if not build_with_healing(project, progress):
        raise RuntimeError(f"Build still failing after {MAX_FIX_RETRIES} fixes. Project is in {project}")
    progress("Deploying")
    url = deploy(project, p)
    open_url(url)
    return url
