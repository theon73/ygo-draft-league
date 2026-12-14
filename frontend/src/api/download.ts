/** Downloads a file the backend serves with its own name (Content-Disposition); the session cookie goes along. */
export function downloadFile(href: string) {
  const a = document.createElement("a");
  a.href = href;
  a.download = "";
  a.click();
}
