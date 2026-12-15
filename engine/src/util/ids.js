import crypto from 'node:crypto'
export const newId = (prefix = '') => prefix + crypto.randomBytes(6).toString('hex')
export const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
export const clamp = (v, lo, hi) => Math.max(lo, Math.min(hi, v))
