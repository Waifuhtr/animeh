/**
 * Bundle the libass worker into `public/jassub/`.
 *
 * jassub ships its worker as an ES module with bare imports, which a browser
 * cannot load directly from node_modules. Pre-bundling it into a self-contained
 * file means the player can point at a plain static URL — the same one whether
 * it runs under Vite, inside WordPress, or from a CDN — instead of depending on
 * whatever bundler happens to host it.
 */
import { build } from 'esbuild'
import { copyFile, mkdir, readFile, writeFile } from 'node:fs/promises'
import { createRequire } from 'node:module'
import { dirname, join } from 'node:path'

const require = createRequire(import.meta.url)
const jassubDist = dirname(require.resolve('jassub/dist/jassub.js'))
const outDir = new URL('../public/jassub/', import.meta.url).pathname

await mkdir(outDir, { recursive: true })

await build({
  entryPoints: [join(jassubDist, 'worker', 'worker.js')],
  outfile: join(outDir, 'jassub-worker.js'),
  bundle: true,
  format: 'esm',
  platform: 'browser',
  target: 'es2022',
  minify: true,
  // The wasm glue resolves its binary at runtime from the URL we pass in.
  external: ['*.wasm'],
  loader: { '.wasm': 'file' },
  logLevel: 'warning',
})

// jassub opens its WebGL2/WebGL1/2D canvas with `desynchronized: true`.
// Android Chrome promotes such a low-latency canvas to a hardware overlay
// plane, and on some GPUs (Adreno 610, seen on a real phone) that plane
// ignores alpha: the subtitle layer becomes a black curtain over the video
// with only the subtitles visible. Patched here, at bundle time, so updating
// the package cannot silently bring it back — and loudly, if the minified
// spelling ever changes.
const workerFile = join(outDir, 'jassub-worker.js')
const workerCode = await readFile(workerFile, 'utf8')
const desync = workerCode.match(/desynchronized:!0/g)?.length ?? 0
if (desync === 0 && !/desynchronized:!1/.test(workerCode)) {
  throw new Error('jassub worker: desynchronized option not found; check the patch in bundle-jassub.mjs')
}
await writeFile(workerFile, workerCode.replaceAll('desynchronized:!0', 'desynchronized:!1'))

for (const file of ['jassub-worker.wasm', 'jassub-worker-modern.wasm']) {
  await copyFile(join(jassubDist, 'wasm', file), join(outDir, file))
}
await copyFile(join(jassubDist, 'default.woff2'), join(outDir, 'default.woff2'))

console.log(`jassub bundled into ${outDir}`)
