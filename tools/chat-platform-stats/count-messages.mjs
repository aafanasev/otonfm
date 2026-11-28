// Counts chat messages per platform, using each author's Firebase Auth sign-in
// provider as the platform: apple.com -> iOS, google.com -> Android.
//
// Cost: one Firestore read per Auth user (a count() query is billed one read per
// 1,000 matches), plus one read for the total. Auth lookups are free.
//
// Usage:
//   npm install
//   GOOGLE_APPLICATION_CREDENTIALS=/path/to/service-account.json node count-messages.mjs [options]
//
// Options (all optional; without them every message is counted):
//   --days N        only messages from the last N days
//   --since DATE    only messages created at or after DATE
//   --until DATE    only messages created before DATE
// DATE is ISO 8601. A bare date such as 2026-11-01 means midnight UTC; add an
// offset for another time zone, such as 2026-11-01T00:00+09:00.
//
// A time timeWindow needs a Firestore composite index on `messages`: `authorId`
// ascending, `createdAt` ascending. Without it the first query fails with a link
// that creates the index.
//
// Download the key from Firebase console > Project settings > Service accounts.
// Keep it outside the repository.

import { parseArgs } from "node:util";
import { initializeApp, applicationDefault } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore, Timestamp } from "firebase-admin/firestore";

const MESSAGES_COLLECTION = "messages";
const CONCURRENCY = 20;

// Checked in order. Apple wins for users who linked both, because the Android
// app offers only Google sign-in, so an Apple-linked user has used iOS.
const PLATFORM_BY_PROVIDER = [
  ["apple.com", "iOS"],
  ["google.com", "Android"],
];

function parseDate(name, value) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) {
    console.error(`Invalid --${name} date: ${value}`);
    process.exit(1);
  }
  return date;
}

function parseWindow() {
  const { values } = parseArgs({
    options: {
      days: { type: "string" },
      since: { type: "string" },
      until: { type: "string" },
    },
  });
  if (values.days !== undefined && values.since !== undefined) {
    console.error("Use either --days or --since, not both.");
    process.exit(1);
  }

  let since = values.since !== undefined ? parseDate("since", values.since) : undefined;
  const until = values.until !== undefined ? parseDate("until", values.until) : undefined;
  if (values.days !== undefined) {
    const days = Number(values.days);
    if (!Number.isInteger(days) || days <= 0) {
      console.error(`--days must be a positive whole number, got: ${values.days}`);
      process.exit(1);
    }
    since = new Date(Date.now() - days * 24 * 60 * 60 * 1000);
  }
  if (since && until && since >= until) {
    console.error("--since must be earlier than --until.");
    process.exit(1);
  }
  return { since, until };
}

const timeWindow = parseWindow();

initializeApp({ credential: applicationDefault() });
const auth = getAuth();
const allMessages = getFirestore().collection(MESSAGES_COLLECTION);

function inWindow(query) {
  let q = query;
  if (timeWindow.since) q = q.where("createdAt", ">=", Timestamp.fromDate(timeWindow.since));
  if (timeWindow.until) q = q.where("createdAt", "<", Timestamp.fromDate(timeWindow.until));
  return q;
}

const messages = inWindow(allMessages);

function platformOf(user) {
  const providers = new Set(user.providerData.map((p) => p.providerId));
  for (const [provider, platform] of PLATFORM_BY_PROVIDER) {
    if (providers.has(provider)) return platform;
  }
  return providers.size > 0 ? `other (${[...providers].sort().join(", ")})` : "other (no provider)";
}

async function listAllUsers() {
  const users = [];
  let pageToken;
  do {
    const page = await auth.listUsers(1000, pageToken);
    users.push(...page.users);
    pageToken = page.pageToken;
  } while (pageToken);
  return users;
}

async function countBy(query) {
  const snapshot = await query.count().get();
  return snapshot.data().count;
}

// Runs fn over items with at most `limit` calls in flight.
async function mapWithConcurrency(items, limit, fn) {
  const results = new Array(items.length);
  let next = 0;
  async function worker() {
    while (next < items.length) {
      const i = next++;
      results[i] = await fn(items[i]);
    }
  }
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, worker));
  return results;
}

const users = await listAllUsers();
const windowLabel = timeWindow.since || timeWindow.until
  ? `from ${timeWindow.since?.toISOString() ?? "the beginning"} to ${timeWindow.until?.toISOString() ?? "now"}`
  : "all time";
console.error(`Counting messages for ${users.length} users, ${windowLabel}...`);

const perUser = await mapWithConcurrency(users, CONCURRENCY, async (user) => ({
  platform: platformOf(user),
  count: await countBy(inWindow(allMessages.where("authorId", "==", user.uid))),
}));

const byPlatform = new Map();
const authorsByPlatform = new Map();
for (const { platform, count } of perUser) {
  if (count === 0) continue;
  byPlatform.set(platform, (byPlatform.get(platform) ?? 0) + count);
  authorsByPlatform.set(platform, (authorsByPlatform.get(platform) ?? 0) + 1);
}

const total = await countBy(messages);
if (total === 0) {
  console.log(`No messages (${windowLabel}).`);
  process.exit(0);
}
const attributed = [...byPlatform.values()].reduce((a, b) => a + b, 0);

const rows = [...byPlatform.entries()]
  .sort((a, b) => b[1] - a[1])
  .map(([platform, count]) => ({
    platform,
    messages: count,
    authors: authorsByPlatform.get(platform),
    share: `${((count / total) * 100).toFixed(1)}%`,
  }));

// Deleted accounts, and messages without an authorId (such as system messages).
const unattributed = total - attributed;
if (unattributed > 0) {
  rows.push({
    platform: "unknown (deleted account or no author)",
    messages: unattributed,
    authors: "",
    share: `${((unattributed / total) * 100).toFixed(1)}%`,
  });
}

console.table(rows);
console.log(`Total messages (${windowLabel}): ${total}`);
