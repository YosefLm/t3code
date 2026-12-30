import { requireOptionalNativeModule } from "expo";

const IDLE_LIMIT_MS = 20_000;

// Only Android has this function, and only in builds that ship it.
const native = requireOptionalNativeModule<{ dropIdleFetchConnections?(): void }>(
  "T3NativeControls",
);

const privateNetwork = requireOptionalNativeModule<{ status(): string }>("T3PrivateNetwork");

// Expo replaces global fetch with a separate client that skips RN's network builder.
// Use the same RN implementation as XMLHttpRequest for the selected private server.
function fetchForOrigin(origin: string): typeof fetch {
  const route = privateNetwork?.status();
  if (route) {
    const url = new URL(origin);
    const target = url.hostname + ":" + (url.port || (url.protocol === "https:" ? "443" : "80"));
    if (route.endsWith(" " + target)) {
      return (require("react-native/Libraries/Network/fetch") as { fetch: typeof fetch }).fetch;
    }
  }
  return fetch;
}

const answeredAt = new Map<string, number>();

/**
 * Android's HTTP client keeps an unused connection for minutes and does not notice when the network
 * silently drops it, so every request sent on it hangs. After a pause or a failure, use a new one.
 */
export const liveFetch: typeof fetch = async (input, init) => {
  const { origin } = new URL(input instanceof Request ? input.url : input);
  const request = fetchForOrigin(origin);
  if (!native?.dropIdleFetchConnections) return request(input, init);
  if (Date.now() - (answeredAt.get(origin) ?? 0) > IDLE_LIMIT_MS) {
    native.dropIdleFetchConnections();
  }
  try {
    const response = await request(input, init);
    answeredAt.set(origin, Date.now());
    return response;
  } catch (error) {
    answeredAt.delete(origin);
    throw error;
  }
};
