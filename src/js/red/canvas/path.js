// Path2D stand-in that records geometry as a path string, so paths can be
// serialized into ops and rebuilt (the built-in Path2D can't be inspected).
// Arc and ellipse use A/E commands with canvas-style arguments.
export const Path = class Path {
  constructor(from) {
    this.d = '';
    this.x = 0;
    this.y = 0;
    if (from == null) this.d = '';
    else if (typeof from === 'string') this.d = from;
    else { this.d = from.d; this.x = from.x; this.y = from.y; }
  }
  translate(dx, dy) {
    const p = new Path(this);
    p.x += dx;
    p.y += dy;
    return p;
  }
  addPath(path) { this.d = this.d + ' ' + path.d; }
  closePath() { this.d += ' Z'; }
  moveTo(x, y) { this.d = this.d + ' M' + x + ' ' + y; }
  lineTo(x, y) { this.d = this.d + ' L' + x + ' ' + y; }
  bezierCurveTo(a, b, c, d, e, f) { this.d = this.d + ' C' + a + ' ' + b + ' ' + c + ' ' + d + ' ' + e + ' ' + f; }
  quadraticCurveTo(a, b, c, d) { this.d = this.d + ' Q' + a + ' ' + b + ' ' + c + ' ' + d; }
  arc(x, y, r, start, end, ccw) { this.d = this.d + ' A' + x + ' ' + y + ' ' + r + ' ' + start + ' ' + end + ' ' + ccw; }
  ellipse(x, y, rx, ry, rot, start, end, ccw) {
    this.d = this.d + ' E' + x + ' ' + y + ' ' + rx + ' ' + ry + ' ' + rot + ' ' + start + ' ' + end + ' ' + ccw;
  }
  rect(x, y, w, h) { this.d = this.d + ' M' + x + ' ' + y + ' h' + w + ' v' + h + ' h' + -w + ' Z'; }
}
