// GBNF grammar for J.A.R.V.I.S. decisions. llama.cpp applies it at the sampler, so the local model can
// only emit a JSON object naming a registered action with arguments of the right shape. Semantic
// validation (registry names, ranges, permissions) still happens in skillRegistry.validateAction.
import { ACTIONS } from './skillRegistry.js'

const esc = s => s.replace(/\\/g, '\\\\').replace(/"/g, '\\"')

function argRule (prm) {
  switch (prm.type) {
    case 'int': return 'int'
    case 'number': return 'num'
    case 'enum': return '(' + prm.values.map(v => `"\\"${esc(v)}\\""`).join(' | ') + ')'
    case 'item': case 'block': case 'entity': return 'ident'
    case 'player': return 'pname'
    default: return 'str'
  }
}

export function buildDecisionGrammar ({ allow = () => true, includeSay = true } = {}) {
  const actions = ACTIONS.filter(allow)
  const rules = []
  const alts = []
  for (const a of actions) {
    const rn = 'act-' + a.name.replace(/[^a-zA-Z0-9]/g, '')
    alts.push(rn)
    const required = a.params.filter(p => !p.optional)
    let body
    if (required.length === 0) body = '"{" ws "}"'
    else body = '"{" ws ' + required.map((p, i) => `${i ? '"," ws ' : ''}"\\"${p.name}\\":" ws ${argRule(p)} ws`).join(' ') + ' "}"'
    rules.push(`${rn} ::= "{" ws "\\"name\\":" ws "\\"${a.name}\\"" ws "," ws "\\"args\\":" ws ${body} ws "}"`)
  }
  const head = [
    'root ::= "{" ws "\\"thought\\":" ws str ws "," ws' + (includeSay ? ' "\\"say\\":" ws str ws "," ws' : '') + ' "\\"action\\":" ws action ws "}"',
    'action ::= ' + alts.join(' | '),
    'str ::= "\\"" ( [^"\\\\\\x00-\\x1f] | "\\\\" ["\\\\/bfnrt] ){0,160} "\\""',
    'ident ::= "\\"" [a-z0-9_]{1,40} "\\""',
    'pname ::= "\\"" [A-Za-z0-9_]{1,16} "\\""',
    'int ::= "-"? [0-9]{1,8}',
    'num ::= "-"? [0-9]{1,8} ("." [0-9]{1,4})?',
    'ws ::= [ ]{0,2}'
  ]
  return head.concat(rules).join('\n') + '\n'
}

// Grammar for short chat replies and recaps (plain text, bounded length, no newlines).
export const CHAT_GRAMMAR = 'root ::= [^\\n\\x00-\\x1f]{1,180}\n'

// Robust JSON extraction for models run without grammar support (fallback path only).
export function parseDecision (text) {
  const s = String(text || '')
  const start = s.indexOf('{')
  if (start < 0) throw new Error('no JSON object in model output')
  let depth = 0; let inStr = false; let escp = false
  for (let i = start; i < s.length; i++) {
    const ch = s[i]
    if (inStr) { if (escp) escp = false; else if (ch === '\\') escp = true; else if (ch === '"') inStr = false; continue }
    if (ch === '"') inStr = true
    else if (ch === '{') depth++
    else if (ch === '}') { depth--; if (depth === 0) return JSON.parse(s.slice(start, i + 1)) }
  }
  throw new Error('unterminated JSON object in model output')
}
