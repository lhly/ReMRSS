globalThis.__remrss = {
  init() {
    return { pages: 0 };
  },
  reduce({ state, event }) {
    if (event.type === "reading.mark") return { state: { pages: Math.min(9999, state.pages + 1) } };
    if (event.type === "reading.reset") return { state: { pages: 0 } };
    return { state };
  }
};
