const path = require('node:path')
const { pathToFileURL } = require('node:url')
const frontend = require('node:module').createRequire(path.resolve('package.json'))
const packageImport = name => import(pathToFileURL(frontend.resolve(name)).href)
async function main() {
  const { createServer } = await packageImport('vite')
  const vue = (await packageImport('@vitejs/plugin-vue')).default
  const backend = { target: 'http://127.0.0.1:18086', changeOrigin: true }
  const server = await createServer({
    configFile: false, envFile: false, plugins: [vue()],
    cacheDir: path.resolve(__dirname, '.local/vite-cache'),
    server: {
      host: '127.0.0.1', port: 5186, strictPort: true,
      fs: { strict: true, allow: [process.cwd()] },
      proxy: { '/api': backend, '/uploads': backend, '/ws': { ...backend, ws: true } },
    },
  })
  await server.listen()
  server.printUrls()
}
main().catch(err => { console.error(err.message); process.exitCode = 1 })
