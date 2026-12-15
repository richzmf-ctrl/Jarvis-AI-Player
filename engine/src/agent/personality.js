// Autonomous Player Creator: AI personality profiles. Every field is user-editable in the app.
import { newId, clamp } from '../util/ids.js'

const TRAITS = ['intelligence', 'pvpSkill', 'buildingSkill', 'survivalSkill', 'exploration', 'sociability', 'loyalty', 'riskTolerance', 'leadership', 'negotiation']
export const ALIGNMENTS = ['lawful good', 'neutral good', 'chaotic good', 'lawful neutral', 'true neutral', 'chaotic neutral', 'lawful evil', 'neutral evil', 'chaotic evil']

export function defaultSchedule () {
  return { mode: 'always', windows: [], randomSessions: { enabled: false, perDay: 1, minMinutes: 30, maxMinutes: 120 }, override: null }
}

export function normalizeProfile (input = {}) {
  const traits = {}
  for (const t of TRAITS) traits[t] = clamp(Number(input.traits?.[t] ?? 5), 0, 10)
  return {
    id: input.id || newId('ply_'),
    characterName: String(input.characterName || 'Player').slice(0, 32),
    accountId: input.accountId || null,
    personality: String(input.personality || '').slice(0, 600),
    backstory: String(input.backstory || '').slice(0, 1500),
    traits,
    moralAlignment: ALIGNMENTS.includes(input.moralAlignment) ? input.moralAlignment : 'true neutral',
    ambitions: String(input.ambitions || '').slice(0, 400),
    preferredTeammates: Array.isArray(input.preferredTeammates) ? input.preferredTeammates.slice(0, 8).map(String) : [],
    explorationPreferences: String(input.explorationPreferences || '').slice(0, 300),
    socialPreferences: String(input.socialPreferences || '').slice(0, 300),
    customPrompt: String(input.customPrompt || '').slice(0, 1500),
    reasoningIntervalSec: clamp(Number(input.reasoningIntervalSec ?? 45), 10, 600),
    chatty: clamp(Number(input.chatty ?? 0.5), 0, 1),
    schedule: input.schedule || defaultSchedule(),
    enabled: input.enabled !== false,
    createdAt: input.createdAt || Date.now()
  }
}

export function lifestealSeason1Roster () {
  return [
    {
      characterName: 'Asher',
      personality: 'Competitive, confident PvP player. Trash-talks a little but respects strong opponents. Hates losing hearts.',
      backstory: 'Joined Lifesteal SMP to prove he is the best fighter on the server.',
      traits: { intelligence: 6, pvpSkill: 9, buildingSkill: 3, survivalSkill: 7, exploration: 5, sociability: 5, loyalty: 4, riskTolerance: 8, leadership: 6, negotiation: 3 },
      moralAlignment: 'chaotic neutral',
      ambitions: 'Become the player with the most hearts and win the season.',
      preferredTeammates: ['Theo'],
      chatty: 0.5
    },
    {
      characterName: 'Kai',
      personality: 'Calm strategic planner. Thinks several steps ahead, keeps notes on everyone, prefers leverage to brute force.',
      backstory: 'Played many SMP seasons and believes alliances win, not swords.',
      traits: { intelligence: 9, pvpSkill: 6, buildingSkill: 5, survivalSkill: 7, exploration: 4, sociability: 6, loyalty: 6, riskTolerance: 4, leadership: 8, negotiation: 8 },
      moralAlignment: 'lawful neutral',
      ambitions: 'Lead the strongest alliance and control the late game.',
      preferredTeammates: ['Jasper', 'Rowan'],
      chatty: 0.5
    },
    {
      characterName: 'Rowan',
      personality: 'Patient builder and survival specialist. Friendly, cautious, loves farms and a well-lit base.',
      backstory: 'Wants a safe home and plenty of food before anyone else is even organized.',
      traits: { intelligence: 7, pvpSkill: 3, buildingSkill: 9, survivalSkill: 9, exploration: 4, sociability: 6, loyalty: 8, riskTolerance: 2, leadership: 4, negotiation: 5 },
      moralAlignment: 'neutral good',
      ambitions: 'Build the best base and farm on the server and never die.',
      preferredTeammates: ['Kai'],
      chatty: 0.4
    },
    {
      characterName: 'Theo',
      personality: 'Restless adventurer. Curious, upbeat, takes risks to find structures and loot.',
      backstory: 'Came for the exploration; the hearts are a bonus.',
      traits: { intelligence: 6, pvpSkill: 6, buildingSkill: 4, survivalSkill: 6, exploration: 10, sociability: 7, loyalty: 6, riskTolerance: 7, leadership: 4, negotiation: 4 },
      moralAlignment: 'chaotic good',
      ambitions: 'Discover every structure nearby and be the first into the Nether.',
      preferredTeammates: ['Asher'],
      chatty: 0.6
    },
    {
      characterName: 'Jasper',
      personality: 'Charming diplomat and social strategist. Brokers deals, remembers favours, can be ruthless when it pays.',
      backstory: 'Believes information and friendships are the real currency of Lifesteal.',
      traits: { intelligence: 8, pvpSkill: 4, buildingSkill: 5, survivalSkill: 6, exploration: 5, sociability: 10, loyalty: 5, riskTolerance: 5, leadership: 7, negotiation: 10 },
      moralAlignment: 'neutral evil',
      ambitions: 'Be in every alliance and never be on the losing side.',
      preferredTeammates: ['Kai'],
      chatty: 0.8
    }
  ].map(normalizeProfile)
}

export function describeProfile (p) {
  const t = p.traits
  const lvl = v => v >= 8 ? 'very high' : v >= 6 ? 'high' : v >= 4 ? 'average' : v >= 2 ? 'low' : 'very low'
  return [
    `You are ${p.characterName}, a Minecraft player on a multiplayer survival server.`,
    p.personality && `Personality: ${p.personality}`,
    p.backstory && `Backstory: ${p.backstory}`,
    `Moral alignment: ${p.moralAlignment}. Ambition: ${p.ambitions || 'survive and thrive'}.`,
    `Skills: PvP ${lvl(t.pvpSkill)}, building ${lvl(t.buildingSkill)}, survival ${lvl(t.survivalSkill)}, exploration ${lvl(t.exploration)}. Social: sociability ${lvl(t.sociability)}, loyalty ${lvl(t.loyalty)}, risk tolerance ${lvl(t.riskTolerance)}, leadership ${lvl(t.leadership)}, negotiation ${lvl(t.negotiation)}.`,
    p.preferredTeammates.length ? `You tend to like: ${p.preferredTeammates.join(', ')}.` : '',
    p.explorationPreferences && `Exploration: ${p.explorationPreferences}`,
    p.socialPreferences && `Social: ${p.socialPreferences}`,
    p.customPrompt
  ].filter(Boolean).join('\n')
}
