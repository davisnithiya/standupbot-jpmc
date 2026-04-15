# StandupBot — Phased Application Spec

## What is StandupBot?

StandupBot is an AI-powered daily standup assistant built for JPMC engineering teams. It guides a team through the full lifecycle of a standup meeting — from setup, through the live meeting, to a post-meeting digest with auto-created action tickets.

The application is structured into **5 phases**. Each phase has a clear purpose, who does what, and what gets produced before moving to the next.

---

## Phase Flow

```
Phase 1          Phase 2           Phase 3              Phase 4           Phase 5
Sprint Setup  →  Submit Updates  →  Pre-Meeting       →  Live Meeting  →  Post-Meeting
                                    Briefing                              Digest
```

---

## Phase 1 — Sprint Setup

**Who:** Scrum master

**What happens:**
The scrum master opens the app and registers the sprint before any team member submits their update. This establishes the context that all later phases are scoped to.

**What the scrum master fills in:**
- Sprint ID (e.g., `SPRINT-42`)
- Day number (e.g., Day 3 of 10)
- Sprint duration in days
- Team size (how many members are expected to submit updates)
- Date

**What the system does:**
- Saves the sprint context on the backend
- Opens a live WebSocket connection so the dashboard auto-updates in real time throughout all later phases
- Moves the app to Phase 2 (Submit Updates)

**Output:** Sprint is registered and ready to accept team updates.

---

## Phase 2 — Submit Updates

**Who:** All team members

**What happens:**
Each team member submits their three standup answers before or at the start of the meeting. Members submit independently — there is no required order.

**What each member fills in:**
- Their name and role
- What they completed yesterday
- What they are doing today
- Any blockers (must type "None" if there are none)

**What the system does:**
- Saves each update keyed to the sprint
- If a member re-submits, their previous answer is replaced
- After each submission, broadcasts the current count (e.g., "3 of 5 updates received") to everyone watching the dashboard in real time
- Publishes each update to Kafka
- When the final expected update arrives (Kafka consumer detects `received >= teamSize`), **automatically triggers Phase 3** — no manual action needed

**Progress indicator:** The UI shows a running count of how many updates have been received vs. expected. The scrum master can also advance to Phase 3 manually if needed.

**Output:** All team updates collected. Briefing generation triggered automatically.

---

## Phase 3 — Pre-Meeting Briefing

**Who:** Scrum master (reads before joining the call)

**What happens:**
The AI analyses all submitted updates as a group and produces a structured briefing for the scrum master to read in ~60 seconds before the meeting starts.

**What the scrum master sees:**

| Section | What it contains |
|---------|-----------------|
| **Team Status Summary** | One paragraph on overall sprint day health |
| **Blockers Detected** | Bullet per blocker — who is blocked and by what |
| **Cross-Dependencies** | Cases where one person's work must finish before another can start |
| **Suggested Meeting Agenda** | Numbered list of topics, most urgent first (max 6 items) |
| **Quick Wins** | Items that can be resolved in under 2 minutes outside the main discussion |

**How it is generated:**
- The AI receives all updates and is instructed to analyse them as a group — not one by one
- Output is capped at 250 words so the scrum master can read it quickly
- The briefing also shows a blocker count badge at the top

**How it is delivered:**
- Pushed automatically to the scrum master's screen over WebSocket the moment it is ready
- Also available via API poll in case the WebSocket message was missed
- Can be manually re-triggered if the Kafka consumer did not fire

**Output:** Scrum master is briefed and ready to run a focused meeting. Clicks "Start Meeting" to move to Phase 4.

---

## Phase 4 — Live Meeting

**Who:** Scrum master + all team members

**What happens:**
The meeting runs. The app provides three tools simultaneously during the meeting.

---

### Tool 1 — Live Q&A Chat

The scrum master or any team member can ask StandupBot questions about the sprint at any point during the meeting.

**How it works:**
- Type a question or pick from four preset quick questions:
  - "Who has blockers today?"
  - "What are the cross-dependencies?"
  - "Is the team on track for this sprint?"
  - "Who is working on what today?"
- The AI answers in max 3 sentences using only the submitted updates — it does not invent information
- Voice input is supported (Chrome/Edge) — press the mic button and speak the question

---

### Tool 2 — Silent Background Listener

StandupBot can silently listen to the meeting conversation and automatically detect blockers, action items, dependencies, and risks as people talk — without anyone having to type anything.

**How it works:**
- Scrum master clicks "Start Listening"
- The browser continuously transcribes speech in the background
- Every time a complete sentence is recognised, it is sent to the AI for analysis
- The AI looks for: blocked work, agreed actions, dependencies, risks raised
- Routine status updates ("I'll continue working on X") are intentionally ignored
- Detected items appear on the Live Action Board instantly

**What gets detected and created:**

| Type | Icon | What it means |
|------|------|---------------|
| BLOCKER | 🚫 | Someone is blocked — always high/critical priority |
| ACTION ITEM | ✅ | A task was agreed during discussion |
| DEPENDENCY | 🔗 | One person is waiting on another |
| RISK | ⚠️ | A risk was raised that needs tracking |

- Each item gets a JIRA-style ticket ID (`STAND-001`, `STAND-002`, …)
- BLOCKER tickets are immediately published to Kafka so downstream systems (JIRA, Slack, etc.) can pick them up in real time
- The source transcript fragment that triggered each item is shown for context

---

### Tool 3 — Team Snapshot

A static read-only panel showing every team member's "today" plan and any pre-submitted blockers, so the scrum master can reference it during the call without switching screens.

---

### Ending the Meeting

When the meeting is done, the scrum master:
1. Clicks "End Standup & Generate Digest"
2. Enters the meeting duration in minutes
3. Optionally types (or dictates) any meeting notes — decisions made, things agreed verbally
4. Clicks "End Meeting & Publish Digest"

This triggers Phase 5.

**Output:** Live action board with detected items. BLOCKER tickets already on Kafka. Meeting notes captured.

---

## Phase 5 — Post-Meeting Digest

**Who:** Generated automatically; visible to all team members

**What happens:**
The AI produces a concise post-meeting digest and extracts all trackable action items as structured tickets. The digest is safe to share with the whole team.

**What the digest contains:**

| Section | What it contains |
|---------|-----------------|
| **What we accomplished yesterday** | Short bullets per member |
| **Today's focus** | What the team is collectively driving toward |
| **Active blockers & owners** | Unresolved blockers with the person responsible |
| **Action items** | Numbered list — what, who owns it, by when if stated |
| **Sprint health** | One sentence: on track / at risk / blocked |

- Max 300 words
- No private information is exposed — the digest is team-safe

**Action tickets:**
- The AI also extracts every blocker and action item as a structured ticket (max 6 tickets)
- Each ticket has: title, description, assignee, priority, and type (BLOCKER / ACTION ITEM / FOLLOW-UP)
- All tickets are published to Kafka for downstream integration

**How it is delivered:**
- Pushed to all connected clients over WebSocket
- Rendered in the Digest view with the markdown summary and a ticket table

**End of session:**
- "Start New Sprint" button resets the entire app back to Phase 1

**Output:** Team digest published. All action tickets on Kafka. Sprint session complete.

---

## Summary

| Phase | Who Acts | Key Input | Key Output |
|-------|----------|-----------|------------|
| 1 — Sprint Setup | Scrum master | Sprint ID, team size, day | Sprint context registered |
| 2 — Submit Updates | All members | Yesterday / Today / Blockers | Updates collected; briefing auto-triggered |
| 3 — Pre-Meeting Briefing | Scrum master reads | (AI uses Phase 2 updates) | Structured briefing with agenda |
| 4 — Live Meeting | Scrum master + team | Questions + speech | Live action board; BLOCKER tickets on Kafka |
| 5 — Post-Meeting Digest | All team views | Meeting notes + duration | Team digest + all tickets on Kafka |
