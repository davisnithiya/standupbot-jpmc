import React, { useEffect, useState } from 'react';
import ReactMarkdown from 'react-markdown';
import { getBriefing, generateBriefing } from '../services/api';

function BriefingView({ sprintId, briefing: wsBriefing, onStartMeeting }) {
  const [briefing, setBriefing] = useState(wsBriefing);
  const [loading, setLoading] = useState(!wsBriefing);
  const [error, setError] = useState(null);

  // If briefing arrived via WebSocket prop, use it. Otherwise fetch.
  useEffect(() => {
    if (wsBriefing) {
      setBriefing(wsBriefing);
      setLoading(false);
      return;
    }

    let cancelled = false;
    setLoading(true);

    // Try to fetch existing briefing first
    getBriefing(sprintId)
      .then((data) => { if (!cancelled) { setBriefing(data); setLoading(false); } })
      .catch(() => {
        // Not ready yet — trigger generation
        generateBriefing(sprintId)
          .then((data) => { if (!cancelled) { setBriefing(data); setLoading(false); } })
          .catch((err) => { if (!cancelled) { setError(err.message); setLoading(false); } });
      });

    return () => { cancelled = true; };
  }, [sprintId, wsBriefing]);

  if (loading) {
    return (
      <div className="card card-centered">
        <div className="spinner" />
        <p className="muted mt-8">Generating AI briefing from team updates…</p>
      </div>
    );
  }

  if (error) {
    return (
      <div className="card card-centered">
        <div className="alert alert-error">{error}</div>
      </div>
    );
  }

  if (!briefing) return null;

  return (
    <div className="card briefing-card">
      <div className="card-header briefing-header">
        <div>
          <h2>Pre-Meeting Briefing</h2>
          <p className="muted">For scrum master only · Generated {new Date(briefing.generatedAt).toLocaleTimeString()}</p>
        </div>
        <div className="briefing-meta">
          {briefing.blockerCount > 0 ? (
            <span className="badge badge-danger">⚠ {briefing.blockerCount} Blocker{briefing.blockerCount > 1 ? 's' : ''}</span>
          ) : (
            <span className="badge badge-success">✓ No Blockers</span>
          )}
          <span className={`badge ${briefing.allUpdatesReceived ? 'badge-success' : 'badge-warning'}`}>
            {briefing.allUpdatesReceived ? '✓ All Updates In' : '⚡ Partial Updates'}
          </span>
        </div>
      </div>

      <div className="markdown-body">
        <ReactMarkdown>{briefing.briefingMarkdown}</ReactMarkdown>
      </div>

      <div className="card-actions">
        <button className="btn btn-primary" onClick={onStartMeeting}>
          Start Meeting →
        </button>
        <button
          className="btn btn-secondary"
          onClick={() => window.print()}
        >
          Print Briefing
        </button>
      </div>
    </div>
  );
}

export default BriefingView;
