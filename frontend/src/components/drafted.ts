// When a Gauntlet deck was drafted (YGO-132, Theo: easier to recognise a deck by than its id): "Dec 3, 9:14 PM" in the
// viewer's own time, with the year when it isn't this year.
export function draftedAt(iso: string): string {
  const d = new Date(iso);
  const thisYear = d.getFullYear() === new Date().getFullYear();
  return d.toLocaleString(undefined, {
    month: "short", day: "numeric", ...(thisYear ? {} : { year: "numeric" }), hour: "numeric", minute: "2-digit",
  });
}
