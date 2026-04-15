import React, { useState } from 'react';
import { registerSprint } from '../services/api';

const DEFAULT_SPRINT = {
  sprintId: '',
  dayNumber: 1,
  teamSize: 5,
  sprintDurationDays: 10,
};

function SprintSetup({ onSprintRegistered }) {
  const [form, setForm] = useState(DEFAULT_SPRINT);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const handleChange = (e) => {
    const { name, value } = e.target;
    setForm((prev) => ({
      ...prev,
      [name]: ['dayNumber', 'teamSize', 'sprintDurationDays'].includes(name)
        ? parseInt(value, 10)
        : value,
    }));
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError(null);
    if (!form.sprintId.trim()) {
      setError('Sprint ID is required.');
      return;
    }
    setLoading(true);
    try {
      const ctx = await registerSprint(form);
      onSprintRegistered(ctx);
    } catch (err) {
      setError(err.message || 'Failed to register sprint. Is the backend running?');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="card card-centered">
      <div className="card-header">
        <h2>Sprint Setup</h2>
        <p className="muted">Register the sprint before team members submit standup updates.</p>
      </div>

      <form onSubmit={handleSubmit} className="form-grid">
        <div className="form-group">
          <label>Sprint ID *</label>
          <input
            name="sprintId"
            value={form.sprintId}
            onChange={handleChange}
            placeholder="e.g. JPMC-Sprint-24"
            required
          />
        </div>

        <div className="form-row">
          <div className="form-group">
            <label>Day Number</label>
            <input
              type="number"
              name="dayNumber"
              value={form.dayNumber}
              onChange={handleChange}
              min={1}
              max={form.sprintDurationDays}
            />
          </div>
          <div className="form-group">
            <label>Sprint Duration (days)</label>
            <input
              type="number"
              name="sprintDurationDays"
              value={form.sprintDurationDays}
              onChange={handleChange}
              min={1}
              max={30}
            />
          </div>
          <div className="form-group">
            <label>Team Size</label>
            <input
              type="number"
              name="teamSize"
              value={form.teamSize}
              onChange={handleChange}
              min={1}
              max={20}
            />
          </div>
        </div>

        {error && <div className="alert alert-error">{error}</div>}

        <button type="submit" className="btn btn-primary" disabled={loading}>
          {loading ? 'Registering…' : 'Register Sprint & Continue'}
        </button>
      </form>
    </div>
  );
}

export default SprintSetup;
