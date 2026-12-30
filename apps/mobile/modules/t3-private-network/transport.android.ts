import { requireOptionalNativeModule } from "expo";
import type { PrivateUpload } from "./transport";

const network = requireOptionalNativeModule<{ status(): string }>("T3PrivateNetwork");

function usesRoute(origin: string): boolean {
  const route = network?.status();
  if (!route) return false;
  const url = new URL(origin);
  const target = url.hostname + ":" + (url.port || (url.protocol === "https:" ? "443" : "80"));
  return route.endsWith(" " + target);
}

export function fetchForOrigin(origin: string): typeof fetch {
  if (!usesRoute(origin)) return fetch;
  return (require("react-native/Libraries/Network/fetch") as { fetch: typeof fetch }).fetch;
}

// React Native streams a URI body through NetworkingModule. Expo File.upload
// uses an independent OkHttp client and cannot reach an app-only address.
export const privateUpload: PrivateUpload = (url, uri, mime, signal, progress) => {
  if (!usesRoute(url)) return null;
  return new Promise((resolve, reject) => {
    const request = new XMLHttpRequest();
    const cancel = () => request.abort();
    const failed = () => reject(new Error("Private upload failed"));
    request.open("POST", url);
    request.withCredentials = false;
    request.setRequestHeader("Content-Type", mime);
    request.upload.onprogress = (event) => progress(event.loaded, event.total);
    request.onload = () => resolve({ status: request.status });
    request.onerror = failed;
    request.ontimeout = failed;
    request.onabort = failed;
    request.onloadend = () => signal.removeEventListener("abort", cancel);
    if (signal.aborted) {
      failed();
      return;
    }
    signal.addEventListener("abort", cancel, { once: true });
    try {
      request.send({ uri } as unknown as XMLHttpRequestBodyInit);
    } catch (error) {
      signal.removeEventListener("abort", cancel);
      reject(error);
    }
  });
};
