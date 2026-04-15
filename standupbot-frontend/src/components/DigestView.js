import React from 'react';
import ReactMarkdown from 'react-markdown';

const PRIORITY_COLORS = { HIGH: '#dc2626', MEDIUM: '#d97706', LOW: '#16a34a' };
const SOURCE_ICONS = { BLOCKER: '🚫', ACTION_ITEM: '✅', FOLLOW_UP: '📌' };

function DigestView({ digest, onNewSprint }) {
  if (!digest) {
    return (
      <div className="card card-centered">
        <p className="muted">No digest available yet.</p>
        <button className="btn btn-secondary mt-8" onClick={onNewSprint}>
          Start New Sprint
        </button>
      </div>
    );
  }

  return (
    <div className="digest-layout">
      {/* Digest markdown */}
      <div className="card digest-card">
        <div className="card-header">
          <h2>Team Digest</h2>
          <p className="muted">
            Published · {new Date(digest.generatedAt).toLocaleString()} ·
            Meeting duration: {digest.meetingDurationMinutes} min
          </p>
        </div>
        <div className="markdown-body">
          <ReactMarkdown>{digest.digestMarkdown}</ReactMarkdown>
        </div>
        <div className="card-actions">
          <button
            className="btn btn-secondary"
            onClick={() => {
              navigator.clipboard.writeText(digest.digestMarkdown);
            }}
          >
            Copy Digest
          </button>
          <button className="btn btn-secondary" onClick={() => window.print()}>
            Print
          </button>
        </div>
      </div>

      {/* Action tickets */}
      <div className="card tickets-card">
        <div className="card-header">
          <h2>Action Tickets</h2>
          <p className="muted">
            {digest.tickets?.length || 0} ticket{digest.tickets?.length !== 1 ? 's' : ''} extracted
            · Published to Kafka
          </p>
        </div>

        {digest.tickets && digest.tickets.length > 0 ? (
          <div className="ticket-list">
            {digest.tickets.map((t, i) => (
              <div key={i} className="ticket-item">
                <div className="ticket-header">
                  <span className="ticket-source">{SOURCE_ICONS[t.sourceType]} {t.sourceType}</span>
                  <span
                    className="ticket-priority"
                    style={{ color: PRIORITY_COLORS[t.priority] }}
                  >
                    {t.priority}
                  </span>
                </div>
                <div className="ticket-title">{t.title}</div>
                <div className="ticket-description">{t.description}</div>
                <div className="ticket-assignee">
                  <span className="muted">Assignee:</span> {t.assignee}
                </div>
              </div>
            ))}
          </div>
        ) : (
          <p className="muted">No action tickets created.</p>
        )}

        <div className="card-actions mt-16">
          <button className="btn btn-primary" onClick={onNewSprint}>
            Start Next Standup
          </button>
          <button
            className="btn btn-secondary"
            onClick={() => {
              const json = JSON.stringify(digest.tickets, null, 2);
              const blob = new Blob([json], { type: 'application/json' });
              const url = URL.createObjectURL(blob);
              const a = document.createElement('a');
              a.href = url;
              a.download = `tickets-${digest.sprintId}.json`;
              a.click();
            }}
          >
            Export Tickets JSON
          </button>
        </div>
      </div>
    </div>
  );
}

export default DigestView;
