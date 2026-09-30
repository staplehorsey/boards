// First visit with no saved library: a board is created and opened.
export default {
  async run({checkpoint}) {
    await checkpoint('boot');
  }
};
