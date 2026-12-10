#!/usr/bin/env node
// 产线设备登记工具
// 功能：批量把 MAC 写入 ai_device（幂等），并为每台设备生成 MAC 二维码和可打印的 A4 贴纸页。
// 默认只生成 SQL 和贴纸，不写库；加 --apply 才会真正写入数据库。
//
// 用法示例：
//   node provision.mjs --input macs.csv --agent-id 2350856df1f94e9f88ad830bde99cc86 --apply
//   node provision.mjs --input macs.txt --agent-id xxx --dry-run
//   MYSQL_PWD=123456 node provision.mjs --help

import { readFileSync, writeFileSync, mkdirSync, existsSync } from 'node:fs'
import { dirname, join, resolve } from 'node:path'
import { spawnSync } from 'node:child_process'
import QRCode from 'qrcode'

const DEFAULT_BOARD = 'bread-compact-wifi-s3cam'
const DEFAULT_APP_VERSION = '2.6.0'

const DEFAULT_DB = {
  host: process.env.DB_HOST || '127.0.0.1',
  port: process.env.DB_PORT || '3306',
  user: process.env.DB_USER || 'root',
  password: process.env.DB_PASSWORD || process.env.MYSQL_PWD || '123456',
  database: process.env.DB_NAME || 'xiaozhi_esp32_server'
}

function printHelp() {
  console.log(`
产线设备登记工具

用法:
  node provision.mjs --input <macs.csv|macs.txt> --agent-id <智能体ID> [选项]

必填:
  --input <file>         MAC 清单文件。支持 .txt（每行一个 MAC）
                         或 .csv（逗号分隔，可选表头 mac,board,alias）
  --agent-id <id>        新设备统一挂载的智能体 ID（ai_agent.id）
                         可按输入文件中的列覆盖，或在 ai_agent 表里查询

可选:
  --user-id <id>         设备归属的控制台用户 ID；不填则自动取该智能体的 user_id
  --board <型号>         默认硬件型号，默认 ${DEFAULT_BOARD}（可按行覆盖）
  --app-version <版本>   默认固件版本，默认 ${DEFAULT_APP_VERSION}（可按行覆盖）
  --out <dir>            输出目录，默认 ./out
  --apply                真正写入数据库（默认只生成 SQL 和贴纸，不写库）
  --no-labels            只生成登记 SQL，不生成二维码贴纸
  --help                 显示本帮助

数据库连接（可用环境变量覆盖）:
  DB_HOST=${DEFAULT_DB.host}  DB_PORT=${DEFAULT_DB.port}  DB_USER=${DEFAULT_DB.user}
  DB_PASSWORD (或 MYSQL_PWD)  DB_NAME=${DEFAULT_DB.database}

输出:
  <out>/provision.sql        幂等登记 SQL（INSERT ... ON DUPLICATE KEY UPDATE）
  <out>/qr/<mac>.png         每台设备的 MAC 二维码
  <out>/labels.html          可直接用浏览器打开打印的 A4 贴纸页

说明:
  二维码内容就是 MAC（如 84:c7:bb:5b:2e:8c），与家长端小程序扫码绑定格式一致。
  写入 ai_device 后，设备联网即可使用，家长用小程序扫码/输入 MAC 即可绑定。
`)
}

function parseArgs(argv) {
  const opts = {
    apply: false,
    labels: true,
    input: '',
    agentId: '',
    userId: '',
    board: DEFAULT_BOARD,
    appVersion: DEFAULT_APP_VERSION,
    out: 'out',
    db: { ...DEFAULT_DB }
  }
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i]
    const next = () => {
      const v = argv[++i]
      if (v === undefined) throw new Error(`参数 ${a} 缺少值`)
      return v
    }
    switch (a) {
      case '--help':
      case '-h':
        printHelp()
        process.exit(0)
        break
      case '--input': opts.input = next(); break
      case '--agent-id': opts.agentId = next(); break
      case '--user-id': opts.userId = next(); break
      case '--board': opts.board = next(); break
      case '--app-version': opts.appVersion = next(); break
      case '--out': opts.out = next(); break
      case '--apply': opts.apply = true; break
      case '--no-labels': opts.labels = false; break
      case '--db-host': opts.db.host = next(); break
      case '--db-port': opts.db.port = next(); break
      case '--db-user': opts.db.user = next(); break
      case '--db-password': opts.db.password = next(); break
      case '--db-name': opts.db.database = next(); break
      default:
        throw new Error(`未知参数: ${a}（用 --help 查看用法）`)
    }
  }
  return opts
}

// 把各种写法统一成 84:c7:bb:5b:2e:8c
function normalizeMac(raw) {
  if (!raw) return ''
  const hex = String(raw).trim().toLowerCase().replace(/[^0-9a-f]/g, '')
  if (hex.length !== 12) return ''
  return hex.match(/.{2}/g).join(':')
}

function parseInputFile(file) {
  const text = readFileSync(file, 'utf8')
  const lines = text.split(/\r?\n/).map(l => l.trim()).filter(l => l && !l.startsWith('#'))
  if (lines.length === 0) throw new Error('输入文件为空')

  // 判断是否 CSV 且带表头
  const firstLower = lines[0].toLowerCase()
  const isCsv = lines[0].includes(',')
  let cols = null
  if (isCsv && /(^|,)\s*(mac|macaddress|mac_address)\s*(,|$)/.test(firstLower)) {
    cols = firstLower.split(',').map(s => s.trim())
    lines.shift()
  }

  const rows = []
  for (const line of lines) {
    let macRaw = line
    let board = ''
    let alias = ''
    let agentId = ''
    if (isCsv) {
      const parts = line.split(',').map(s => s.trim())
      if (cols) {
        const get = name => {
          const idx = cols.indexOf(name)
          return idx >= 0 ? (parts[idx] || '') : ''
        }
        macRaw = get('mac') || get('macaddress') || get('mac_address')
        board = get('board')
        alias = get('alias')
        agentId = get('agentid') || get('agent_id')
      } else {
        macRaw = parts[0] || ''
        board = parts[1] || ''
        alias = parts[2] || ''
        agentId = parts[3] || ''
      }
    } else {
      // txt：支持 "mac" 或 "mac 型号 别名"
      const parts = line.split(/\s+/)
      macRaw = parts[0]
      board = parts[1] || ''
      alias = parts[2] || ''
    }
    const mac = normalizeMac(macRaw)
    if (!mac) {
      console.warn(`[跳过] 无法识别的 MAC 行: ${line}`)
      continue
    }
    rows.push({ mac, board, alias, agentId })
  }

  // 按 MAC 去重，后者覆盖前者
  const map = new Map()
  for (const r of rows) map.set(r.mac, r)
  return [...map.values()]
}

function sqlEscape(v) {
  if (v === null || v === undefined) return 'NULL'
  return `'${String(v).replace(/\\/g, '\\\\').replace(/'/g, "''")}'`
}

function buildSql(items, userId) {
  const values = items.map(it => {
    const board = sqlEscape(it.board || null)
    const alias = sqlEscape(it.alias || null)
    return `(${sqlEscape(it.mac)}, ${userId ? userId : 'NULL'}, ${sqlEscape(it.mac)}, 1, ${board}, ${alias}, ${sqlEscape(it.agentId)}, ${sqlEscape(it.appVersion)}, 0, ${userId ? userId : 'NULL'}, NOW(), ${userId ? userId : 'NULL'}, NOW())`
  })
  return `-- 产线设备登记，生成时间 ${new Date().toISOString()}
-- 幂等：已存在的设备只更新型号/固件/智能体，不覆盖归属和别名
INSERT INTO ai_device
  (id, user_id, mac_address, auto_update, board, alias, agent_id, app_version, sort, creator, create_date, updater, update_date)
VALUES
${values.join(',\n')}
ON DUPLICATE KEY UPDATE
  mac_address = VALUES(mac_address),
  board = VALUES(board),
  app_version = VALUES(app_version),
  agent_id = VALUES(agent_id),
  user_id = IFNULL(user_id, VALUES(user_id)),
  update_date = NOW();
`
}

function runMysql(db, sqlText) {
  const args = ['-h', db.host, '-P', db.port, '-u', db.user, db.database]
  const res = spawnSync('mysql', args, {
    input: sqlText,
    env: { ...process.env, MYSQL_PWD: db.password },
    encoding: 'utf8'
  })
  if (res.error) {
    if (res.error.code === 'ENOENT') {
      throw new Error('未找到 mysql 命令，请安装 MySQL 客户端，或不加 --apply 只生成 SQL 手动执行')
    }
    throw res.error
  }
  if (res.status !== 0) {
    throw new Error(`写入数据库失败:\n${res.stderr || res.stdout}`)
  }
}

function queryScalar(db, sql) {
  const args = ['-N', '-B', '-h', db.host, '-P', db.port, '-u', db.user, db.database, '-e', sql]
  const res = spawnSync('mysql', args, {
    env: { ...process.env, MYSQL_PWD: db.password },
    encoding: 'utf8'
  })
  if (res.error) {
    if (res.error.code === 'ENOENT') throw new Error('未找到 mysql 命令，无法查询数据库')
    throw res.error
  }
  if (res.status !== 0) throw new Error(`查询数据库失败:\n${res.stderr || res.stdout}`)
  return (res.stdout || '').trim()
}

async function generateLabels(items, outDir) {
  const qrDir = join(outDir, 'qr')
  mkdirSync(qrDir, { recursive: true })

  const cells = []
  for (const it of items) {
    const dataUrl = await QRCode.toDataURL(it.mac, { margin: 1, width: 320 })
    const fname = it.mac.replace(/:/g, '-') + '.png'
    // 同时落一份 PNG 文件，方便单独使用
    await QRCode.toFile(join(qrDir, fname), it.mac, { margin: 1, width: 512 })
    const sub = [it.alias, it.board].filter(Boolean).join(' · ')
    cells.push(`
      <div class="label">
        <img class="qr" src="${dataUrl}" alt="${it.mac}" />
        <div class="mac">${it.mac}</div>
        ${sub ? `<div class="sub">${escapeHtml(sub)}</div>` : ''}
      </div>`)
  }

  const html = `<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<title>设备二维码贴纸</title>
<style>
  * { box-sizing: border-box; }
  body { margin: 0; font-family: -apple-system, "PingFang SC", "Microsoft YaHei", sans-serif; background: #fff; }
  .grid { display: grid; grid-template-columns: repeat(3, 1fr); gap: 4mm; padding: 6mm; }
  .label {
    border: 1px dashed #ccc; border-radius: 2mm; padding: 3mm;
    display: flex; flex-direction: column; align-items: center; justify-content: center;
    break-inside: avoid; page-break-inside: avoid;
  }
  .qr { width: 38mm; height: 38mm; image-rendering: pixelated; }
  .mac { margin-top: 1.5mm; font-family: ui-monospace, Menlo, monospace; font-size: 9pt; letter-spacing: 0.4pt; }
  .sub { margin-top: 0.8mm; font-size: 7pt; color: #666; text-align: center; }
  @page { size: A4; margin: 0; }
  @media print { .label { border-color: #eee; } }
</style>
</head>
<body>
  <div class="grid">${cells.join('')}</div>
</body>
</html>`
  writeFileSync(join(outDir, 'labels.html'), html)
  return join(outDir, 'labels.html')
}

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
}

async function main() {
  let opts
  try {
    opts = parseArgs(process.argv.slice(2))
  } catch (e) {
    console.error(`错误: ${e.message}`)
    process.exit(1)
  }

  if (!opts.input) {
    console.error('错误: 缺少 --input <文件>（用 --help 查看用法）')
    process.exit(1)
  }
  if (!opts.agentId) {
    console.error('错误: 缺少 --agent-id <智能体ID>（用 --help 查看用法）')
    process.exit(1)
  }
  if (!existsSync(opts.input)) {
    console.error(`错误: 输入文件不存在: ${resolve(opts.input)}`)
    process.exit(1)
  }

  const items = parseInputFile(opts.input)
  if (items.length === 0) {
    console.error('错误: 没有解析到有效的 MAC')
    process.exit(1)
  }

  // 每行可单独指定 agent-id / board / app-version
  for (const it of items) {
    if (!it.agentId) it.agentId = opts.agentId
    it.board = it.board || opts.board
    it.appVersion = it.appVersion || opts.appVersion
  }

  // 确定归属用户：优先 --user-id，其次查智能体的 user_id
  let userId = opts.userId ? String(opts.userId) : ''
  if (!userId && opts.apply) {
    try {
      const uid = queryScalar(opts.db, `SELECT user_id FROM ai_agent WHERE id=${sqlEscape(opts.agentId)} LIMIT 1`)
      if (!uid || uid === 'NULL') {
        console.error(`错误: 智能体 ${opts.agentId} 不存在或没有归属用户，请检查 --agent-id`)
        process.exit(1)
      }
      userId = uid
    } catch (e) {
      console.error(`错误: ${e.message}`)
      process.exit(1)
    }
  }

  const outDir = resolve(opts.out)
  mkdirSync(outDir, { recursive: true })

  const sql = buildSql(items, userId)
  const sqlPath = join(outDir, 'provision.sql')
  writeFileSync(sqlPath, sql)

  console.log(`\n解析到 ${items.length} 台设备，智能体: ${opts.agentId}`)
  console.log(`登记 SQL: ${sqlPath}`)

  let labelsPath = ''
  if (opts.labels) {
    labelsPath = await generateLabels(items, outDir)
    console.log(`二维码贴纸: ${labelsPath}`)
  }

  if (opts.apply) {
    console.log('\n正在写入数据库 ...')
    try {
      runMysql(opts.db, sql)
    } catch (e) {
      console.error(`错误: ${e.message}`)
      process.exit(1)
    }
    console.log(`已写入 ${items.length} 台设备到 ai_device（已存在的设备不会覆盖归属和别名）`)
  } else {
    console.log('\n[未写库] 当前为预览模式。确认无误后加 --apply 重新运行即可写入数据库。')
  }

  console.log('\n下一步：打开 labels.html 打印贴纸；设备联网后家长用小程序扫码或输入 MAC 绑定。\n')
}

main()
