import SockJS from 'sockjs-client';
import { Client } from '@stomp/stompjs';

let stompClient = null;

/**
 * Connects to the Spring Boot WebSocket endpoint and sets up subscriptions.
 *
 * @param {object} opts
 * @param {function} opts.onConnect   - Called when STOMP session is established.
 * @param {function} opts.onDisconnect - Called when connection closes.
 * @param {Array}   opts.subscriptions - Array of { topic, handler } objects.
 */
export function connectWebSocket({ onConnect, onDisconnect, subscriptions = [] }) {
  stompClient = new Client({
    webSocketFactory: () => new SockJS('/ws-standup'),
    reconnectDelay: 5000,
    onConnect: (frame) => {
      console.log('WebSocket connected:', frame.headers.server);
      subscriptions.forEach(({ topic, handler }) => {
        stompClient.subscribe(topic, (msg) => {
          try {
            handler(JSON.parse(msg.body));
          } catch (e) {
            console.error('Failed to parse WebSocket message:', e);
          }
        });
      });
      if (onConnect) onConnect();
    },
    onDisconnect: () => {
      console.log('WebSocket disconnected');
      if (onDisconnect) onDisconnect();
    },
    onStompError: (frame) => {
      console.error('STOMP error:', frame.headers.message);
    },
  });

  stompClient.activate();
}

export function disconnectWebSocket() {
  if (stompClient && stompClient.active) {
    stompClient.deactivate();
    stompClient = null;
  }
}

/** Send a message to a STOMP destination (used for WebSocket Q&A). */
export function sendWsMessage(destination, payload) {
  if (stompClient && stompClient.active) {
    stompClient.publish({
      destination,
      body: JSON.stringify(payload),
    });
  } else {
    console.warn('WebSocket not connected — falling back to REST');
  }
}
