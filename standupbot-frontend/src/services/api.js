import axios from 'axios';

const BASE = '/api';

const api = axios.create({ baseURL: BASE });

// ── Sprint ──────────────────────────────────────────────────────────────────

export const registerSprint = async (ctx) => {
  const { data } = await api.post('/standup/sprint', ctx);
  return data;
};

export const getSprint = async (sprintId) => {
  const { data } = await api.get(`/standup/sprint/${sprintId}`);
  return data;
};

// ── Updates ─────────────────────────────────────────────────────────────────

export const submitStandupUpdate = async (update) => {
  const { data } = await api.post('/standup/update', update);
  return data;
};

export const getUpdates = async (sprintId) => {
  const { data } = await api.get(`/standup/${sprintId}/updates`);
  return data;
};

// ── Briefing ─────────────────────────────────────────────────────────────────

export const getBriefing = async (sprintId) => {
  const { data } = await api.get(`/standup/${sprintId}/briefing`);
  return data;
};

export const generateBriefing = async (sprintId) => {
  const { data } = await api.post(`/standup/${sprintId}/briefing/generate`);
  return data;
};

// ── Q&A ──────────────────────────────────────────────────────────────────────

export const askQuestion = async (question) => {
  const { data } = await api.post('/standup/question', question);
  return data;
};

// ── Meeting ──────────────────────────────────────────────────────────────────

export const endMeeting = async (req) => {
  const { data } = await api.post('/meeting/end', req);
  return data;
};

export const getDigest = async (sprintId) => {
  const { data } = await api.get(`/meeting/${sprintId}/digest`);
  return data;
};

export const analyzeSpeech = async (req) => {
  const { data } = await api.post('/meeting/analyze-speech', req);
  return data;
};

export const getLiveItems = async (sprintId) => {
  const { data } = await api.get(`/meeting/${sprintId}/live-items`);
  return data;
};
