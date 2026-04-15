import React, { useState, useEffect, useCallback } from 'react';
import StandupForm from './components/StandupForm';
import BriefingView from './components/BriefingView';
import MeetingView from './components/MeetingView';
import DigestView from './components/DigestView';
import SprintSetup from './components/SprintSetup';
import { connectWebSocket, disconnectWebSocket } from './services/websocket';

/**
 * App.js — root component
 *
 * Phase routing:
 *  setup   → Register sprint
 *  submit  → Team members submit standup updates
 *  before  → Scrum master views briefing (auto-generated when all updates in)
 *  during  → Live Q&A during the meeting
 *  after   → Digest + action tickets post-meeting
 */
function App() {
  const [phase, setPhase] = useState('setup');
  const [sprintContext, setSprintContext] = useState(null);
  const [updates, setUpdates] = useState([]);
  const [briefing, setBriefing] = useState(null);
  const [digest, setDigest] = useState(null);
  const [updateProgress, setUpdateProgress] = useState({ received: 0, expected: 5 });
  const [wsConnected, setWsConnected] = useState(false);
  const [notification, setNotification] = useState(null);

  const notify = (msg, type = 'info') => {
    setNotification({ msg, type });
    setTimeout(() => setNotification(null), 4000);
  };

  // ── WebSocket setup ───────────────────────────────────────────────────────

  useEffect(() => {
    if (!sprintContext) return;

    const sprintId = sprintContext.sprintId;

    connectWebSocket({
      onConnect: () => setWsConnected(true),
      onDisconnect: () => setWsConnected(false),
      subscriptions: [
        {
          topic: `/topic/updates/${sprintId}`,
          handler: (data) => {
            setUpdateProgress({ received: data.received, expected: data.expected });
            if (data.allReceived) {
              notify('All updates received — briefing being generated…', 'success');
            }
          },
        },
        {
          topic: `/topic/briefing/${sprintId}`,
          handler: (data) => {
            setBriefing(data);
            notify('Briefing ready for scrum master review', 'success');
          },
        },
        {
          topic: `/topic/digest/${sprintId}`,
          handler: (data) => {
            setDigest(data);
            notify('Meeting digest published to the team', 'success');
          },
        },
      ],
    });

    return () => disconnectWebSocket();
  }, [sprintContext]);

  // ── Sprint registration complete ──────────────────────────────────────────

  const handleSprintRegistered = useCallback((ctx) => {
    setSprintContext(ctx);
    setUpdateProgress({ received: 0, expected: ctx.teamSize });
    setPhase('submit');
    notify(`Sprint ${ctx.sprintId} registered — team can now submit updates`, 'success');
  }, []);

  // ── All updates submitted ─────────────────────────────────────────────────

  const handleUpdateSubmitted = useCallback((updatedList, progress) => {
    setUpdates(updatedList);
    setUpdateProgress(progress);
  }, []);

  // ── Phase transitions ─────────────────────────────────────────────────────

  const goToBriefing = () => setPhase('before');
  const goToMeeting = () => setPhase('during');
  const goToDigest = (digestData) => {
    setDigest(digestData);
    setPhase('after');
  };
  const resetSession = () => {
    setPhase('setup');
    setSprintContext(null);
    setUpdates([]);
    setBriefing(null);
    setDigest(null);
    setUpdateProgress({ received: 0, expected: 5 });
  };

  // ── Render ────────────────────────────────────────────────────────────────

  return (
    <div className="app-shell">
      {/* Header */}
      <header className="app-header">
        <div className="header-brand">
          <span className="header-logo">🤖</span>
          <div>
            <h1 className="header-title">StandupBot</h1>
            <span className="header-subtitle">JPMC Engineering · Agile Standup Assistant</span>
          </div>
        </div>
        <div className="header-right">
          {sprintContext && (
            <div className="sprint-badge">
              <span className="sprint-id">{sprintContext.sprintId}</span>
              <span className="sprint-day">Day {sprintContext.dayNumber}</span>
            </div>
          )}
          <div className={`ws-indicator ${wsConnected ? 'connected' : 'disconnected'}`}>
            {wsConnected ? '● Live' : '○ Offline'}
          </div>
        </div>
      </header>

      {/* Phase nav */}
      <nav className="phase-nav">
        {['setup', 'submit', 'before', 'during', 'after'].map((p, i) => (
          <div
            key={p}
            className={`phase-step ${phase === p ? 'active' : ''} ${
              ['setup', 'submit', 'before', 'during', 'after'].indexOf(phase) > i ? 'done' : ''
            }`}
          >
            <span className="phase-num">{i + 1}</span>
            <span className="phase-label">
              {p === 'setup' ? 'Sprint Setup' :
               p === 'submit' ? 'Submit Updates' :
               p === 'before' ? 'Pre-Meeting Briefing' :
               p === 'during' ? 'Live Meeting' : 'Post-Meeting Digest'}
            </span>
          </div>
        ))}
      </nav>

      {/* Notification toast */}
      {notification && (
        <div className={`toast toast-${notification.type}`}>
          {notification.msg}
        </div>
      )}

      {/* Main content */}
      <main className="app-main">
        {phase === 'setup' && (
          <SprintSetup onSprintRegistered={handleSprintRegistered} />
        )}

        {phase === 'submit' && sprintContext && (
          <StandupForm
            sprintContext={sprintContext}
            progress={updateProgress}
            onUpdateSubmitted={handleUpdateSubmitted}
            onReadyForBriefing={goToBriefing}
          />
        )}

        {phase === 'before' && sprintContext && (
          <BriefingView
            sprintId={sprintContext.sprintId}
            briefing={briefing}
            onStartMeeting={goToMeeting}
          />
        )}

        {phase === 'during' && sprintContext && (
          <MeetingView
            sprintContext={sprintContext}
            updates={updates}
            onEndMeeting={goToDigest}
            notify={notify}
          />
        )}

        {phase === 'after' && (
          <DigestView
            digest={digest}
            onNewSprint={resetSession}
          />
        )}
      </main>

      <footer className="app-footer">
        Powered by Claude AI · Apache Kafka · Spring Boot · © 2026 JPMorgan Chase
      </footer>
    </div>
  );
}

export default App;
