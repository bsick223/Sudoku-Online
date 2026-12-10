// Small, inspectable state machines. Unknown events are ignored at external boundaries;
// invalid definitions fail early. Effects stay with the caller, after a successful transition.
export function createMachine(name, initial, transitions) {
  const graph = Object.freeze(Object.fromEntries(Object.entries(transitions).map(([state, events]) => [state, Object.freeze({ ...events })])));
  if (!Object.hasOwn(graph, initial)) throw new Error(`${name}: unknown initial state ${initial}`);
  for (const events of Object.values(graph)) {
    for (const target of Object.values(events)) {
      if (!Object.hasOwn(graph, target)) throw new Error(`${name}: unknown target state ${target}`);
    }
  }
  let state = initial;
  return Object.freeze({
    name,
    transitions: graph,
    get state() { return state; },
    can(event) { return Object.hasOwn(graph[state], event); },
    send(event) {
      if (!this.can(event)) return false;
      state = graph[state][event];
      return true;
    },
  });
}

export const connectionTransitions = Object.freeze({
  closed: { connect: 'connecting' },
  connecting: { opened: 'open', retry: 'reconnecting', unauthorized: 'unauthorized', replaced: 'replaced', disconnect: 'closed' },
  open: { retry: 'reconnecting', unauthorized: 'unauthorized', replaced: 'replaced', disconnect: 'closed' },
  reconnecting: { opened: 'open', retry: 'reconnecting', unauthorized: 'unauthorized', replaced: 'replaced', disconnect: 'closed' },
  replaced: { connect: 'connecting', disconnect: 'closed' },
  unauthorized: { connect: 'connecting', disconnect: 'closed' },
});

export const gameTransitions = Object.freeze({
  countdown: { start: 'playing', finish: 'over' },
  playing: { finish: 'over' },
  over: {},
});

export const previewTransitions = Object.freeze({
  unavailable: {},
  voting: { allow: 'enabled', deny: 'disabled', end: 'disabled' },
  enabled: { end: 'disabled' },
  disabled: {},
});

export const previewDisplayTransitions = Object.freeze({
  hidden: { request: 'requesting', end: 'hidden' },
  requesting: { show: 'visible', reject: 'hidden', end: 'hidden' },
  visible: { expire: 'hidden', end: 'hidden' },
});

export const modalTransitions = Object.freeze({
  open: { escape: 'escape_held', confirm: 'confirming', close: 'closed' },
  escape_held: { release: 'confirmation_pending', close: 'closed' },
  confirmation_pending: { confirm: 'confirming', close: 'closed' },
  confirming: { cancel: 'open', close: 'closed' },
  closed: {},
});

export const requestTransitions = Object.freeze({
  idle: { load: 'loading', dispose: 'disposed' },
  loading: { load: 'loading', succeed: 'ready', fail: 'error', dispose: 'disposed' },
  ready: { load: 'loading', dispose: 'disposed' },
  error: { load: 'loading', dispose: 'disposed' },
  disposed: {},
});

/** A request owns a generation: late replies and replies after disposal cannot update a view. */
export function createRequestState() {
  const machine = createMachine('request', 'idle', requestTransitions);
  let generation = 0;
  return Object.freeze({
    get state() { return machine.state; },
    begin() { return machine.send('load') ? ++generation : null; },
    isCurrent(ticket) { return ticket !== null && ticket === generation && machine.state === 'loading'; },
    settle(ticket, event = 'succeed') {
      return this.isCurrent(ticket) && machine.send(event);
    },
    dispose() { machine.send('dispose'); },
  });
}
