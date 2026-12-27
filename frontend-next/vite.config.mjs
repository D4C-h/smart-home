import vue from '../frontend/node_modules/@vitejs/plugin-vue/dist/index.mjs'
import {fileURLToPath} from 'node:url'
const path=s=>fileURLToPath(new URL(s,import.meta.url))
export default {plugins:[vue()],publicDir:path('../frontend/public'),resolve:{alias:{vue:path('../frontend/node_modules/vue/dist/vue.runtime.esm-bundler.js')}},server:{fs:{allow:[path('.'),path('../frontend')]},proxy:{'/api':'http://127.0.0.1:8080'}}}
