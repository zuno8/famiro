export const config = {
  projectId: import.meta.env.VITE_FIREBASE_PROJECT_ID as string,
  apiKey: import.meta.env.VITE_FIREBASE_API_KEY as string,
  appId: import.meta.env.VITE_FIREBASE_APP_ID as string | undefined,
  database: import.meta.env.VITE_FIRESTORE_DATABASE as string,
  apiBase: (import.meta.env.VITE_API_BASE as string | undefined) ?? '/api',
  turnstileSiteKey: import.meta.env.VITE_TURNSTILE_SITE_KEY as string,
};
