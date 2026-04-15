import React, { useState, useRef, useEffect, useCallback } from 'react';
import { askQuestion, endMeeting, analyzeSpeech } from '../services/api';

const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;

const PRIORITY_COLOR = { CRITICAL: '#dc2626', HIGH: '#ea580c', MEDIUM: '#d97706', LOW: '#65a30d' };
const TYPE_ICON = { BLOCKER: '🚫', ACTION_ITEM: '✅', DEPENDENCY: '🔗', RISK: '⚠️' };

const QUICK_QUESTIONS = [
  'Who has blockers today?',
  'What are the cross-dependencies?',
  'Is the team on track for this sprint?',
  'Who is working on what today?',
];

function MeetingView({ sprintContext, updates, onEndMeeting, notify }) {
  // ── Q&A chat state ─────────────────────────────────────────────
  const [messages, setMessages] = useState([{
    from: 'bot',
    text: `Meeting started for **${sprintContext.sprintId}**. Ask me anything about team status, blockers, or sprint progress.`,
  }]);
  const [question, setQuestion] = useState('');
  const [askedBy, setAskedBy] = useState('');
  const [qaLoading, setQaLoading] = useState(false);
  const chatEndRef = useRef(null);

  // ── Manual voice state (Q&A + notes dictation) ─────────────────
  const [isListeningQ, setIsListeningQ] = useState(false);
  const [isListeningN, setIsListeningN] = useState(false);
  const manualRecRef = useRef(null);

  // ── Silent background listener state ──────────────────────────
  const [silentListening, setSilentListening] = useState(false);
  const [activeSpeaker, setActiveSpeaker] = useState('');
  const [actionItems, setActionItems] = useState([]);
  const [analyzing, setAnalyzing] = useState(false);
  const silentRecRef = useRef(null);
  const silentRestartRef = useRef(null);

  // ── End meeting state ──────────────────────────────────────────
  const [endForm, setEndForm] = useState({ meetingNotes: '', durationMinutes: 15 });
  const [endLoading, setEndLoading] = useState(false);
  const [showEndForm, setShowEndForm] = useState(false);

  // ── Auto-scroll chat ───────────────────────────────────────────
  useEffect(() => {
    chatEndRef.current?.scrollIntoView({ behavior: 'smooth' });
  }, [messages]);

  // ── Cleanup on unmount ─────────────────────────────────────────
  useEffect(() => {
    return () => {
      manualRecRef.current?.stop();
      silentRestartRef.current = null;
      silentRecRef.current?.stop();
    };
  }, []);

  // ── Manual voice (Q input or notes textarea) ───────────────────
  const startVoice = useCallback((target) => {
    if (!SpeechRecognition) {
      notify('Voice input requires Chrome or Edge.', 'error');
      return;
    }
    manualRecRef.current?.stop();
    const rec = new SpeechRecognition();
    rec.lang = 'en-US';
    rec.interimResults = false;
    rec.maxAlternatives = 1;
    rec.onresult = (e) => {
      const transcript = e.results[0][0].transcript;
      if (target === 'question') {
        setQuestion((prev) => prev ? prev + ' ' + transcript : transcript);
      } else {
        setEndForm((prev) => ({
          ...prev,
          meetingNotes: prev.meetingNotes ? prev.meetingNotes + ' ' + transcript : transcript,
        }));
      }
    };
    rec.onerror = () => {
      if (target === 'question') setIsListeningQ(false);
      else setIsListeningN(false);
    };
    rec.onend = () => {
      if (target === 'question') setIsListeningQ(false);
      else setIsListeningN(false);
    };
    manualRecRef.current = rec;
    rec.start();
    if (target === 'question') setIsListeningQ(true);
    else setIsListeningN(true);
  }, [notify]);

  const stopVoice = useCallback((target) => {
    manualRecRef.current?.stop();
    if (target === 'question') setIsListeningQ(false);
    else setIsListeningN(false);
  }, []);

  // ── Silent background listener ─────────────────────────────────
  const sendTranscriptForAnalysis = useCallback(async (transcript) => {
    if (!transcript || transcript.trim().length < 8) return;
    setAnalyzing(true);
    try {
      const items = await analyzeSpeech({
        sprintId: sprintContext.sprintId,
        transcript,
        speaker: activeSpeaker || 'Unknown',
      });
      if (items && items.length > 0) {
        setActionItems((prev) => {
          const existingIds = new Set(prev.map((i) => i.id));
          const newOnes = items.filter((i) => !existingIds.has(i.id));
          return newOnes.length ? [...newOnes, ...prev] : prev;
        });
        const blockers = items.filter((i) => i.type === 'BLOCKER');
        if (blockers.length > 0) {
          notify(`🚫 ${blockers.length} blocker(s) detected — ticket(s) created`, 'error');
        } else {
          notify(`✅ ${items.length} action item(s) captured`, 'success');
        }
      }
    } catch (_) {
      // silently ignore — never disrupt the meeting
    } finally {
      setAnalyzing(false);
    }
  }, [sprintContext.sprintId, activeSpeaker, notify]);

  const startSilentListening = useCallback(() => {
    if (!SpeechRecognition) {
      notify('Silent listening requires Chrome or Edge.', 'error');
      return;
    }
    const buildRec = () => {
      const rec = new SpeechRecognition();
      rec.lang = 'en-US';
      rec.continuous = true;
      rec.interimResults = false;
      rec.maxAlternatives = 1;
      rec.onresult = (e) => {
        const transcript = Array.from(e.results)
          .slice(e.resultIndex)
          .filter((r) => r.isFinal)
          .map((r) => r[0].transcript)
          .join(' ')
          .trim();
        if (transcript) sendTranscriptForAnalysis(transcript);
      };
      rec.onerror = (e) => {
        if (e.error === 'no-speech') return;
        if (e.error === 'not-allowed') {
          notify('Microphone access denied.', 'error');
          setSilentListening(false);
          silentRestartRef.current = null;
        }
      };
      rec.onend = () => {
        if (silentRestartRef.current) {
          silentRestartRef.current = setTimeout(() => {
            try { silentRecRef.current?.start(); } catch (_) {}
          }, 300);
        }
      };
      return rec;
    };
    const rec = buildRec();
    silentRecRef.current = rec;
    silentRestartRef.current = true;
    try {
      rec.start();
      setSilentListening(true);
    } catch (e) {
      notify('Could not start microphone: ' + e.message, 'error');
    }
  }, [sendTranscriptForAnalysis, notify]);

  const stopSilentListening = useCallback(() => {
    silentRestartRef.current = null;
    silentRecRef.current?.stop();
    setSilentListening(false);
  }, []);

  // ── Q&A send ───────────────────────────────────────────────────
  const sendQuestion = async (e) => {
    e.preventDefault();
    if (!question.trim()) return;
    const userMsg = { from: 'user', text: question, author: askedBy || 'Team' };
    setMessages((prev) => [...prev, userMsg]);
    setQuestion('');
    setQaLoading(true);
    try {
      const data = await askQuestion({
        sprintId: sprintContext.sprintId,
        question: userMsg.text,
        askedBy: askedBy || null,
      });
      setMessages((prev) => [...prev, { from: 'bot', text: data.answer }]);
    } catch (err) {
      setMessages((prev) => [...prev, { from: 'bot', text: `Error: ${err.message}`, isError: true }]);
    } finally {
      setQaLoading(false);
    }
  };

  // ── End meeting ────────────────────────────────────────────────
  const handleEndMeeting = async (e) => {
    e.preventDefault();
    setEndLoading(true);
    try {
      const digest = await endMeeting({
        sprintId: sprintContext.sprintId,
        durationMinutes: endForm.durationMinutes,
        meetingNotes: endForm.meetingNotes || 'No additional notes.',
      });
      notify('Digest generated and tickets published to Kafka', 'success');
      onEndMeeting(digest);
    } catch (err) {
      notify(`Failed to end meeting: ${err.message}`, 'error');
    } finally {
      setEndLoading(false);
    }
  };

  // ── Render ─────────────────────────────────────────────────────
  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>

      {/* ── Silent Listener Banner ── */}
      <div className="card" style={{ padding: '12px 20px' }}>
        <div style={{ display: 'flex', alignItems: 'center', gap: '16px', flexWrap: 'wrap' }}>
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px', flex: 1 }}>
            <span style={{ fontSize: '22px' }}>{silentListening ? '🔴' : '⚫'}</span>
            <div>
              <strong>{silentListening ? 'Listening silently…' : 'Silent Listener'}</strong>
              <p className="muted" style={{ margin: 0 }}>
                {silentListening
                  ? 'Transcribing conversation — blockers and action items appear on the board automatically.'
                  : 'Start to let StandupBot silently detect blockers and create action items in real-time.'}
              </p>
            </div>
          </div>
          <input
            style={{ width: '170px', padding: '6px 10px', border: '1px solid #d1d5db', borderRadius: '6px' }}
            value={activeSpeaker}
            onChange={(e) => setActiveSpeaker(e.target.value)}
            placeholder="Current speaker…"
            disabled={silentListening}
          />
          <button
            className={`btn ${silentListening ? 'btn-danger' : 'btn-primary'}`}
            onClick={silentListening ? stopSilentListening : startSilentListening}
          >
            {silentListening ? '⏹ Stop Listening' : '🎙 Start Listening'}
          </button>
          {analyzing && <span className="muted" style={{ fontSize: '12px' }}>Analyzing…</span>}
        </div>
      </div>

      <div className="two-col">

        {/* ── Left: Chat Q&A ── */}
        <div className="card chat-card">
          <div className="card-header">
            <h2>Live Meeting Q&A</h2>
            <p className="muted">Ask StandupBot questions during the standup</p>
          </div>

          <div className="chip-group">
            {QUICK_QUESTIONS.map((q) => (
              <button key={q} className="chip" onClick={() => setQuestion(q)}>{q}</button>
            ))}
          </div>

          <div className="chat-messages">
            {messages.map((m, i) => (
              <div key={i} className={`chat-message ${m.from === 'bot' ? 'bot' : 'user'}`}>
                {m.from === 'user' && <span className="chat-author">{m.author}: </span>}
                <span className={m.isError ? 'text-danger' : ''}>{m.text}</span>
              </div>
            ))}
            {qaLoading && (
              <div className="chat-message bot">
                <span className="typing-indicator">StandupBot is thinking…</span>
              </div>
            )}
            <div ref={chatEndRef} />
          </div>

          <form onSubmit={sendQuestion} className="chat-input-row">
            <input
              className="chat-name-input"
              value={askedBy}
              onChange={(e) => setAskedBy(e.target.value)}
              placeholder="Your name (optional)"
            />
            <input
              className="chat-question-input"
              value={question}
              onChange={(e) => setQuestion(e.target.value)}
              placeholder="Ask a question… or use 🎤"
              disabled={qaLoading}
            />
            <button
              type="button"
              className={`btn ${isListeningQ ? 'btn-danger' : 'btn-secondary'}`}
              onClick={() => isListeningQ ? stopVoice('question') : startVoice('question')}
            >
              {isListeningQ ? '⏹ Stop' : '🎤'}
            </button>
            <button type="submit" className="btn btn-primary" disabled={qaLoading || !question.trim()}>
              Ask
            </button>
          </form>
        </div>

        {/* ── Right: Action Board + Snapshot + End Meeting ── */}
        <div style={{ display: 'flex', flexDirection: 'column', gap: '16px' }}>

          {/* Live Action Board */}
          <div className="card">
            <div className="card-header" style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center' }}>
              <div>
                <h2>Live Action Board</h2>
                <p className="muted">Auto-detected blockers &amp; action items</p>
              </div>
              {actionItems.length > 0 && (
                <span style={{
                  background: '#dc2626', color: '#fff', borderRadius: '999px',
                  padding: '2px 10px', fontSize: '12px', fontWeight: 700,
                }}>
                  {actionItems.filter((i) => i.type === 'BLOCKER').length} blocker
                  {actionItems.filter((i) => i.type === 'BLOCKER').length !== 1 ? 's' : ''}
                </span>
              )}
            </div>

            {actionItems.length === 0 ? (
              <div style={{ textAlign: 'center', padding: '24px 0', color: '#94a3b8' }}>
                <div style={{ fontSize: '32px', marginBottom: '8px' }}>🎙</div>
                <p>Start the silent listener above.<br />Blockers and action items will appear here automatically.</p>
              </div>
            ) : (
              <div className="ticket-list">
                {actionItems.map((item) => (
                  <div key={item.id} className="ticket-item" style={{
                    borderLeft: `4px solid ${PRIORITY_COLOR[item.priority] || '#94a3b8'}`,
                  }}>
                    <div className="ticket-header">
                      <span className="ticket-source">{TYPE_ICON[item.type]} {item.ticketId}</span>
                      <span className="ticket-priority" style={{ color: PRIORITY_COLOR[item.priority] }}>
                        {item.priority}
                      </span>
                    </div>
                    <div className="ticket-title">{item.jiraTitle}</div>
                    <div className="ticket-description">{item.description}</div>
                    <div className="ticket-assignee">
                      👤 <strong>{item.assignee || 'Unassigned'}</strong>
                      {item.sourceFragment && (
                        <span className="muted" style={{ marginLeft: '8px', fontStyle: 'italic' }}>
                          "{item.sourceFragment.length > 60
                            ? item.sourceFragment.slice(0, 60) + '…'
                            : item.sourceFragment}"
                        </span>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          {/* Team Snapshot */}
          <div className="card">
            <div className="card-header"><h2>Team Snapshot</h2></div>
            <div className="member-list">
              {updates && updates.length > 0 ? updates.map((u) => (
                <div key={u.memberName} className={`member-row ${u.hasBlocker ? 'has-blocker' : ''}`}>
                  <div className="member-name">{u.memberName} <span className="role-tag">{u.role}</span></div>
                  <div className="member-today"><strong>Today:</strong> {u.doingToday}</div>
                  {u.hasBlocker && (
                    <div className="member-blocker"><span className="blocker-icon">⚠</span> {u.blockers}</div>
                  )}
                </div>
              )) : (
                <p className="muted">Updates will appear here once submitted.</p>
              )}
            </div>
          </div>

          {/* End Meeting */}
          <div className="card">
            <div className="card-header"><h2>End Meeting</h2></div>
            {!showEndForm ? (
              <button className="btn btn-secondary" onClick={() => setShowEndForm(true)}>
                End Standup &amp; Generate Digest
              </button>
            ) : (
              <form onSubmit={handleEndMeeting} className="form-grid">
                <div className="form-group">
                  <label>Meeting Duration (minutes)</label>
                  <input
                    type="number" min={1} max={60}
                    value={endForm.durationMinutes}
                    onChange={(e) => setEndForm((p) => ({ ...p, durationMinutes: parseInt(e.target.value, 10) }))}
                  />
                </div>
                <div className="form-group">
                  <label>
                    Meeting Notes
                    <button
                      type="button"
                      className={`btn btn-sm ${isListeningN ? 'btn-danger' : 'btn-secondary'}`}
                      onClick={() => isListeningN ? stopVoice('notes') : startVoice('notes')}
                      style={{ marginLeft: '8px', padding: '2px 8px', fontSize: '0.8rem' }}
                    >
                      {isListeningN ? '⏹ Stop' : '🎤 Dictate'}
                    </button>
                  </label>
                  <textarea
                    rows={4}
                    value={endForm.meetingNotes}
                    onChange={(e) => setEndForm((p) => ({ ...p, meetingNotes: e.target.value }))}
                    placeholder="e.g. Agreed to unblock Alice by deprioritising JIRA-456."
                  />
                </div>
                <div className="form-row">
                  <button type="submit" className="btn btn-primary" disabled={endLoading}>
                    {endLoading ? 'Generating digest…' : 'End Meeting & Publish Digest'}
                  </button>
                  <button type="button" className="btn btn-secondary" onClick={() => setShowEndForm(false)}>
                    Cancel
                  </button>
                </div>
              </form>
            )}
          </div>

        </div>
      </div>
    </div>
  );
}

export default MeetingView;
