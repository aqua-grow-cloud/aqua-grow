// The farms are in India. In UTC an Indian morning is still yesterday until 5:30, and the browser may be
// anywhere, so neither decides what today is.
const indianDate = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Kolkata', year: 'numeric', month: '2-digit', day: '2-digit',
});

/** Today on the farm, as 'YYYY-MM-DD'. */
export function farmToday(): string {
  const part = Object.fromEntries(indianDate.formatToParts(new Date()).map(({ type, value }) => [type, value]));
  return `${part.year}-${part.month}-${part.day}`;
}

/** This month on the farm, as 'YYYY-MM'. */
export function farmMonth(): string {
  return farmToday().slice(0, 7);
}
