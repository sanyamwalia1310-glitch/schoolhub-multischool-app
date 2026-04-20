/**
 * Import function triggers from their respective submodules:
 *
 * const {onCall} = require("firebase-functions/v2/https");
 * const {onDocumentWritten} = require("firebase-functions/v2/firestore");
 *
 * See a full list of supported triggers at https://firebase.google.com/docs/functions
 */

const functions = require("firebase-functions/v1");
const {logger} = require("firebase-functions/v1");
const admin = require("firebase-admin");
const crypto = require("crypto");

admin.initializeApp();

const sanitizeTopic = (value) =>
  value
    .toString()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "_")
    .replace(/^_+|_+$/g, "");

const userTopic = (username) => `user_${sanitizeTopic(username)}`;
const roleTopic = (role) => `role_${sanitizeTopic(role)}`;
const classTopic = (className) => `class_${sanitizeTopic(className)}`;
const audienceTopic = (role, className) =>
  `audience_${sanitizeTopic(role)}_${sanitizeTopic(className)}`;

exports.sharedStateNotifier = functions.firestore
  .document("shared_state/{docId}")
  .onWrite((change, context) => {
    const beforeEvent = change.before.exists ? change.before.data()?.last_event : "";
    const afterEvent = change.after.exists ? change.after.data()?.last_event : "";
    if (!afterEvent || afterEvent === beforeEvent) {
      return;
    }
    let parsed = null;
    try {
      parsed = JSON.parse(afterEvent);
    } catch (error) {
      logger.error("Unable to parse last_event JSON", error);
      return;
    }

    const title = parsed.title || "Cambridge National School";
    const message = parsed.message || "Check the app for the latest notification.";
    const role = parsed.role || "";
    const className = parsed.className || "";
    const targetUsername = parsed.targetUsername || "";
    const notifiableTypes = new Set([
      "announcement_publish",
      "announcement_update",
      "events",
      "attendance",
      "homework_publish",
      "homework_submission",
      "marks",
      "feedback",
      "feedback_reply",
      "admission",
      "admission_reply",
    ]);

    if (!notifiableTypes.has(parsed.type || "")) {
      return;
    }

    const topics = new Set();
    if (targetUsername) {
      topics.add(userTopic(targetUsername));
    } else if (role && className) {
      topics.add(audienceTopic(role, className));
    } else if (className) {
      topics.add(classTopic(className));
    } else if (role) {
      topics.add(roleTopic(role));
    }
    if (topics.size === 0) {
      return;
    }

    const payload = {
      android: {
        priority: "high",
      },
      data: {
        title,
        message,
        event_type: parsed.type || "",
        role,
        class_name: className,
        target: targetUsername,
      },
    };

    const sends = Array.from(topics).map((topic) =>
      admin
        .messaging()
        .send({...payload, topic})
        .then(() => logger.info("Sent realtime notification to", topic))
        .catch((error) => logger.error("Error sending to topic", topic, error))
    );
    return Promise.all(sends);
  });

const RECOVERY_SECRET_ENV = "RECOVERY_SECRET";
const recoveryAttempts = new Map();
const SHARED_STATE_COLLECTION = "shared_state";
const SHARED_STATE_DOCUMENT = "schoolhub";
const KEY_OUR_SCHOLARS = "our_scholars";
const KEY_SCHOOL_CONTACT = "school_contact";
const KEY_SCHOOL_CONTENT = "school_content";

const DEFAULT_OUR_SCHOLARS = [
  {
    title: "Proud CNS achievers",
    subtitle: "Celebrate academic toppers, competition winners, and student achievements here. Admin can update this message for everyone.",
    badge: "Scholars",
  },
];

const DEFAULT_SCHOOL_CONTACT = [
  {
    title: "Contact: +91 98765 43210",
    subtitle: "Email: info@cnspaunta.edu",
    badge: "Office: 9:00 AM - 3:00 PM",
  },
];

const DEFAULT_SCHOOL_CONTENT = [
  {
    title: "School content",
    subtitle: "CAMBRIDGE NATIONAL SCHOOL PAUNTA is designed to keep everyday school communication, academics, and administration in one place.\n\nAdmin users can manage shared school data directly inside the app. Facilities, events, student profiles, attendance records, timetable entries, gallery photos, feedback, and admission enquiries are visible across the matching screens.\n\nTeachers can manage attendance and homework. Students can track attendance percentage, assigned homework, marks, and profile information.\n\nGallery image updates are now designed for Firebase-backed sharing so changes can be seen by all users on connected devices.",
    badge: "CNS",
  },
];

function parseArrayJson(raw) {
  try {
    const parsed = JSON.parse(raw || "[]");
    return Array.isArray(parsed) ? parsed : [];
  } catch (e) {
    return [];
  }
}

function buildDownloadUrl(bucketName, filePath, token) {
  const encoded = encodeURIComponent(filePath);
  return `https://firebasestorage.googleapis.com/v0/b/${bucketName}/o/${encoded}?alt=media&token=${token}`;
}

function galleryTitleFromPath(filePath) {
  const base = filePath.split("/").pop() || "Gallery image";
  const noExt = base.replace(/\.[^/.]+$/, "");
  const cleaned = noExt
    .replace(/^\d+_/, "")
    .replace(/[_-]+/g, " ")
    .trim();
  return cleaned ? cleaned.replace(/\b\w/g, (c) => c.toUpperCase()) : "Gallery image";
}

function recoverySecret() {
  return String(process.env[RECOVERY_SECRET_ENV] || "").trim();
}

function isRecoveryRateLimited(req) {
  const key = req.get("x-forwarded-for") || req.ip || "unknown";
  const now = Date.now();
  const windowMs = 60 * 1000;
  const maxAttempts = 5;
  const attempts = (recoveryAttempts.get(key) || []).filter((ts) => now - ts < windowMs);
  attempts.push(now);
  recoveryAttempts.set(key, attempts);
  return attempts.length > maxAttempts;
}

exports.recoverGalleryFromStorage = functions.https.onRequest(async (req, res) => {
  try {
    if (req.method !== "POST") {
      res.status(405).json({ok: false, error: "Use POST."});
      return;
    }
    if (isRecoveryRateLimited(req)) {
      res.status(429).json({ok: false, error: "Too many requests."});
      return;
    }
    const expectedSecret = recoverySecret();
    if (!expectedSecret) {
      res.status(503).json({ok: false, error: "Recovery is not configured."});
      return;
    }
    const secret = req.query.secret || req.get("x-recovery-secret");
    if (secret !== expectedSecret) {
      res.status(403).json({ok: false, error: "Forbidden"});
      return;
    }

    const bucket = admin.storage().bucket();
    const [files] = await bucket.getFiles({prefix: "gallery/"});
    const imageFiles = files.filter((file) => {
      const name = file.name || "";
      return (
        !name.endsWith("/") &&
        /\.(png|jpg|jpeg|webp)$/i.test(name)
      );
    });

    const recovered = [];
    for (const file of imageFiles) {
      const [metadata] = await file.getMetadata();
      const existingToken = metadata.metadata && metadata.metadata.firebaseStorageDownloadTokens;
      const token = existingToken || crypto.randomUUID();
      if (!existingToken) {
        await file.setMetadata({
          metadata: {
            ...(metadata.metadata || {}),
            firebaseStorageDownloadTokens: token,
          },
        });
      }
      recovered.push({
        id: Date.now() + recovered.length,
        title: galleryTitleFromPath(file.name),
        subtitle: "Recovered from Firebase Storage",
        imageUrl: buildDownloadUrl(bucket.name, file.name, token),
        imageResName: "",
      });
    }

    const docRef = admin.firestore().collection(SHARED_STATE_COLLECTION).doc(SHARED_STATE_DOCUMENT);
    const snap = await docRef.get();
    const data = snap.exists ? snap.data() : {};
    const existingGallery = parseArrayJson(data.gallery);
    const existingUrls = new Set(existingGallery.map((it) => (it.imageUrl || "").trim()).filter(Boolean));
    const merged = [...existingGallery];
    for (const item of recovered) {
      if (!existingUrls.has(item.imageUrl)) merged.push(item);
    }

    const existingScholars = parseArrayJson(data[KEY_OUR_SCHOLARS]);
    const existingContact = parseArrayJson(data[KEY_SCHOOL_CONTACT]);
    const existingContent = parseArrayJson(data[KEY_SCHOOL_CONTENT]);

    const scholarsToSave = existingScholars.length > 0 ? existingScholars : DEFAULT_OUR_SCHOLARS;
    const contactToSave = existingContact.length > 0 ? existingContact : DEFAULT_SCHOOL_CONTACT;
    const contentToSave = existingContent.length > 0 ? existingContent : DEFAULT_SCHOOL_CONTENT;

    await docRef.set(
      {
        gallery: JSON.stringify(merged),
        [KEY_OUR_SCHOLARS]: JSON.stringify(scholarsToSave),
        [KEY_SCHOOL_CONTACT]: JSON.stringify(contactToSave),
        [KEY_SCHOOL_CONTENT]: JSON.stringify(contentToSave),
        updatedAt: Date.now(),
        last_event: JSON.stringify({
          id: `event_${Date.now()}_server_recovery`,
          type: "content_recovered",
          title: "School content recovered",
          message: `${recovered.length} gallery image(s) recovered and school details restored.`,
          actor: "Server Recovery",
          role: "",
          className: "",
          targetUsername: "",
          sourceDeviceId: "server_recovery",
          timestamp: Date.now(),
        }),
      },
      {merge: true}
    );

    res.json({
      ok: true,
      scanned: imageFiles.length,
      recovered: recovered.length,
      mergedCount: merged.length,
      scholarsCount: scholarsToSave.length,
      contactCount: contactToSave.length,
      contentCount: contentToSave.length,
    });
  } catch (error) {
    logger.error("recoverGalleryFromStorage failed", error);
    res.status(500).json({ok: false, error: error.message || "Recovery failed"});
  }
});
