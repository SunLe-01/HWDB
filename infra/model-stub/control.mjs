const mode = process.argv[2];
if (!new Set(["normal", "timeout", "invalid_json", "unavailable"]).has(mode)) {
  process.exitCode = 2;
} else {
  const response = await fetch("http://127.0.0.1:8082/control/mode", {
    method: "PUT",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ mode }),
  });
  if (!response.ok) {
    process.exitCode = 1;
  }
}
