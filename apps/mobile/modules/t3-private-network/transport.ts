export const privateFetch: typeof fetch = (input, init) => fetch(input, init);

export type PrivateUpload = (
  url: string,
  uri: string,
  mime: string,
  signal: AbortSignal,
  progress: (sent: number, total: number) => void,
) => Promise<{ status: number }> | null;

export const privateUpload: PrivateUpload = () => null;
