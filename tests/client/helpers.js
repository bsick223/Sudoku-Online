import { JSDOM } from 'jsdom';

export function installDOM() {
  const dom = new JSDOM('<button id="outside">Outside</button><main id="view"></main><div id="modal-root"></div><div id="toast-root"></div>', { url: 'http://localhost:8080/#/game' });
  for (const key of ['window', 'document', 'Node', 'HTMLElement', 'HTMLInputElement', 'HTMLTextAreaElement', 'localStorage', 'location']) {
    globalThis[key] = dom.window[key];
  }
  return dom;
}

export class FakeSocket {
  static OPEN = 1;
  static CONNECTING = 0;
  static instances = [];
  readyState = 0;
  sent = [];
  constructor(url) { this.url = url; FakeSocket.instances.push(this); }
  open() { this.readyState = 1; this.onopen?.(); }
  close() { this.readyState = 3; }
  end(code = 1006) { this.readyState = 3; this.onclose?.({ code }); }
  message(message) { this.onmessage?.({ data: JSON.stringify(message) }); }
  send(message) { this.sent.push(JSON.parse(message)); }
}

export const tick = () => new Promise(resolve => setTimeout(resolve, 5));
export function deferred() {
  let resolve, reject;
  const promise = new Promise((yes, no) => { resolve = yes; reject = no; });
  return { promise, resolve, reject };
}
