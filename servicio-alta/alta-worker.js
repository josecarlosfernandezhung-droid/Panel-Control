/* Servicio de alta de tiendas (Cloudflare Worker)
   - Guarda TU token de GitHub como secreto (nunca viaja dentro de la app).
   - POST /alta  : crea un repositorio VACÍO para el cliente (sin plantilla; el diseño es el del catálogo compartido que publica el panel) y le da una clave propia.
   - /gh/...     : proxy hacia la API de GitHub, limitado al repositorio de ESE cliente.
   - /admin/...  : lista / revoca clientes (solo con tu ADMIN_KEY).
   Variables (Settings → Variables): GH_TOKEN (secreto), ADMIN_KEY (secreto), OWNER, ORG (solo si OWNER es una organización), MAX_DIA (opcional), KV: CLIENTES */
const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET,POST,PUT,PATCH,DELETE,OPTIONS',
  'Access-Control-Allow-Headers': 'Content-Type,X-Cliente,X-Admin,Accept',
  'Access-Control-Expose-Headers': 'Retry-After,X-RateLimit-Remaining,X-RateLimit-Reset,Content-Type',
};
const J = (o, s) => new Response(JSON.stringify(o), { status: s || 200, headers: Object.assign({ 'Content-Type': 'application/json' }, CORS) });
const dig = (x) => String(x || '').replace(/\D+/g, '');
const dia = () => new Date().toISOString().slice(0, 10);
const esp = (ms) => new Promise((r) => setTimeout(r, ms));
function clave() { const b = new Uint8Array(24); crypto.getRandomValues(b); return btoa(String.fromCharCode(...b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, ''); }
async function gh(env, path, method, body) {
  const r = await fetch('https://api.github.com' + path, {
    method: method || 'GET',
    headers: { Authorization: 'Bearer ' + env.GH_TOKEN, Accept: 'application/vnd.github+json', 'User-Agent': 'alta-worker', 'X-GitHub-Api-Version': '2022-11-28', 'Content-Type': 'application/json' },
    body: body ? JSON.stringify(body) : undefined,
  });
  let j = {}; try { j = await r.json(); } catch (e) { }
  return { ok: r.ok, status: r.status, j };
}
async function contar(env, k, max, ttl) {
  const n = +(await env.CLIENTES.get(k)) || 0;
  if (n >= max) return false;
  await env.CLIENTES.put(k, String(n + 1), { expirationTtl: ttl || 90000 });
  return true;
}
/* Repo vacío (sin plantilla): solo un index.html que lleva al catálogo, que el panel del cliente publica en /catalogo/ */
const REDIR = '<!doctype html><html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Catálogo</title><script>location.replace("catalogo/"+location.search+location.hash)</script><meta http-equiv="refresh" content="1;url=catalogo/"></head><body style="font-family:sans-serif;text-align:center;padding:40px"><p>Abriendo el catálogo… <a href="catalogo/">toca aquí</a></p></body></html>';
const b64 = (t) => btoa(String.fromCharCode(...new TextEncoder().encode(t)));
async function crearRepo(env, slug, negocio) {
  const ruta = env.ORG ? '/orgs/' + env.ORG + '/repos' : '/user/repos';
  return gh(env, ruta, 'POST', { name: slug, description: 'Catálogo de ' + negocio, private: false, auto_init: true });
}
async function sembrar(env, repo, rama) {
  const R = '/repos/' + env.OWNER + '/' + repo;
  for (let i = 0; i < 6; i++) {
    const a = await gh(env, R + '/contents/index.html', 'PUT', { message: 'Sitio inicial', content: b64(REDIR), branch: rama });
    if (a.ok || a.status === 422) { await gh(env, R + '/contents/datos/catalogo.json', 'PUT', { message: 'Datos iniciales', content: b64('{}'), branch: rama }); return true; } await esp(1200);
  }
  return false;
}
async function alta(req, env) {
  let b; try { b = await req.json(); } catch (e) { return J({ error: 'Datos inválidos' }, 400); }
  const nombre = String(b.nombre || '').trim().slice(0, 60), negocio = String(b.negocio || '').trim().slice(0, 60), tel = dig(b.telefono), slug = String(b.slug || '').toLowerCase();
  if (!nombre || !negocio) return J({ error: 'Faltan tu nombre y el nombre del negocio.' }, 400);
  if (tel.length < 8 || tel.length > 15) return J({ error: 'Escribe tu teléfono con código de país.' }, 400);
  if (!/^[a-z0-9][a-z0-9-]{1,28}[a-z0-9]$/.test(slug)) return J({ error: 'La dirección debe tener de 3 a 30 letras minúsculas, números o guiones.' }, 400);
  const ip = req.headers.get('CF-Connecting-IP') || 'x';
  if (!(await contar(env, 'd:' + dia(), +env.MAX_DIA || 30))) return J({ error: 'Hoy se alcanzó el límite de altas. Intenta mañana.' }, 429);
  if (!(await contar(env, 'ip:' + ip + ':' + dia(), 5))) return J({ error: 'Demasiados intentos desde este teléfono. Intenta mañana.' }, 429);
  let k = req.headers.get('X-Cliente') || '', cli = k ? JSON.parse((await env.CLIENTES.get('c:' + k)) || 'null') : null;
  if (!cli) {
    if (await env.CLIENTES.get('t:' + tel)) return J({ error: 'Este teléfono ya está registrado. Si cambiaste de teléfono, escríbeme para recuperarlo.' }, 409);
    k = clave(); cli = { tel, nombre, negocio, repos: [], ts: Date.now() };
  }
  if (await env.CLIENTES.get('r:' + slug)) return J({ error: 'Esa dirección ya está en uso. Elige otra.' }, 409);
  const g = await crearRepo(env, slug, negocio);
  if (!g.ok) return J({ error: g.status === 422 ? 'Esa dirección ya está en uso. Elige otra.' : 'No se pudo crear el sitio (' + (g.j.message || g.status) + ')' }, g.status === 422 ? 409 : 502);
  const rama = g.j.default_branch || 'main';
  await sembrar(env, slug, rama);
  for (let i = 0; i < 3; i++) { const p = await gh(env, '/repos/' + env.OWNER + '/' + slug + '/pages', 'POST', { source: { branch: rama, path: '/' } }); if (p.ok || p.status === 409 || p.status === 422) break; await esp(1500); }
  cli.repos.push(slug); cli.negocio = cli.negocio || negocio;
  await env.CLIENTES.put('c:' + k, JSON.stringify(cli));
  await env.CLIENTES.put('t:' + tel, k);
  await env.CLIENTES.put('r:' + slug, k);
  return J({ ok: true, clave: k, owner: env.OWNER, repo: slug, branch: rama, url: 'https://' + env.OWNER + '.github.io/' + slug + '/' });
}
const PERMITIDO = /^\/(contents|git|pages|actions|releases|branches|commits|tags|readme|compare|issues|languages|topics)(\/|$)/;
const PROHIBIDO = /^\/(collaborators|keys|hooks|invitations|transfer|forks|rulesets|actions\/(secrets|variables|runners|permissions)|branches\/[^/]+\/protection)(\/|$)/;
async function proxy(req, env, url) {
  const k = req.headers.get('X-Cliente') || '';
  const cli = k ? JSON.parse((await env.CLIENTES.get('c:' + k)) || 'null') : null;
  if (!cli) return J({ message: 'Clave de cliente inválida' }, 401);
  const m = /^\/gh(\/repos\/([^/]+)\/([^/]+))(\/.*)?$/.exec(url.pathname);
  if (!m || m[2].toLowerCase() !== String(env.OWNER).toLowerCase() || !cli.repos.some((r) => r.toLowerCase() === m[3].toLowerCase())) return J({ message: 'Sin acceso a ese repositorio' }, 403);
  const resto = m[4] || '', metodo = req.method;
  if (!resto) { if (metodo !== 'GET') return J({ message: 'No permitido' }, 403); }
  else if (!PERMITIDO.test(resto) || PROHIBIDO.test(resto) || (metodo === 'DELETE' && /^\/pages/.test(resto))) return J({ message: 'No permitido' }, 403);
  const h = { Authorization: 'Bearer ' + env.GH_TOKEN, Accept: req.headers.get('Accept') || 'application/vnd.github+json', 'User-Agent': 'alta-worker', 'X-GitHub-Api-Version': '2022-11-28' };
  const ct = req.headers.get('Content-Type'); if (ct) h['Content-Type'] = ct;
  const r = await fetch('https://api.github.com' + m[1] + resto + url.search, { method: metodo, headers: h, body: ['GET', 'HEAD'].includes(metodo) ? undefined : req.body });
  const out = new Headers(CORS);
  ['Content-Type', 'Retry-After', 'X-RateLimit-Remaining', 'X-RateLimit-Reset'].forEach((n) => { const v = r.headers.get(n); if (v) out.set(n, v); });
  return new Response(r.body, { status: r.status, headers: out });
}
async function admin(req, env, url) {
  if (!env.ADMIN_KEY || req.headers.get('X-Admin') !== env.ADMIN_KEY) return J({ error: 'No autorizado' }, 401);
  if (url.pathname === '/admin/lista') {
    const l = await env.CLIENTES.list({ prefix: 'c:' }), out = [];
    for (const x of l.keys) { const c = JSON.parse((await env.CLIENTES.get(x.name)) || 'null'); if (c) out.push({ id: x.name.slice(2, 8), tel: c.tel, nombre: c.nombre, negocio: c.negocio, repos: c.repos, fecha: new Date(c.ts).toISOString() }); }
    return J(out);
  }
  if (url.pathname === '/admin/revocar' && req.method === 'POST') {
    const b = await req.json().catch(() => ({})), tel = dig(b.telefono), k = await env.CLIENTES.get('t:' + tel);
    if (!k) return J({ error: 'No existe' }, 404);
    await env.CLIENTES.delete('c:' + k); await env.CLIENTES.delete('t:' + tel);
    return J({ ok: true });
  }
  return J({ error: 'No existe' }, 404);
}
export default {
  async fetch(req, env) {
    if (req.method === 'OPTIONS') return new Response(null, { status: 204, headers: CORS });
    const url = new URL(req.url);
    try {
      if (url.pathname === '/alta' && req.method === 'POST') return await alta(req, env);
      if (url.pathname.startsWith('/gh/')) return await proxy(req, env, url);
      if (url.pathname.startsWith('/admin/')) return await admin(req, env, url);
      if (url.pathname === '/') return J({ ok: true });
    } catch (e) { return J({ error: 'Error del servicio' }, 500); }
    return J({ error: 'No existe' }, 404);
  },
};
