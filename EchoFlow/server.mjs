import {createServer} from 'node:http'
import {readFile} from 'node:fs/promises'
import './web/protocol.js'

const files = {'/style.css':'style.css','/app.js':'app.js','/compass.js':'compass.js','/protocol.js':'protocol.js','/':'index.html','/vue.global.prod.js':'vue.global.prod.js','/plax.png':'plax.png'}
createServer(async (req,res)=>{
  if (req.method !== 'GET') return res.writeHead(405).end()
  const path = (req.url || '/').split('?')[0]
  if (path === '/api/protocol') return res.writeHead(200,{'Content-Type':'application/json'}).end(JSON.stringify(globalThis.protocol))
  const file = Object.hasOwn(files,path) && files[path]
  if (!file) return res.writeHead(404).end()
  const mime = file.endsWith('css')?'text/css':file.endsWith('js')?'application/javascript':file.endsWith('png')?'image/png':'text/html'
  try {
    const body = await readFile(new URL('./web/'+file,import.meta.url))
    res.writeHead(200,{'Content-Type':mime+'; charset=utf-8'}).end(body)
  } catch { res.writeHead(500).end() }
}).listen(4173,'127.0.0.1',()=>console.log('http://127.0.0.1:4173'))
