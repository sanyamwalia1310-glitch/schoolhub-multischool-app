# SchoolHub Multi-School App

Native Android school app template for a future multi-school Firebase setup.

This folder is separate from the current single-school app:

- Current app: `C:\Users\ASUS\school-management-app\android-app`
- Multi-school app: `C:\Users\ASUS\school-management-app\multi-school-app`

The Android application ID for this app is:

```text
com.schoolhub.multischool
```

Use a separate Firebase project for this app. Do not reuse the current single-school Firebase project.

## Public Repo Safety

This repository is safe to keep public when real project files stay local:

- Do not commit `app/google-services.json`, `.firebaserc`, `.env*`, `keystore.properties`, or signing keys.
- Create a new Firebase project for multi-school use.
- Add an Android app in that Firebase project with package name `com.schoolhub.multischool`.
- Copy the new Firebase `google-services.json` to `app/google-services.json` locally.
- Copy `.firebaserc.example` to `.firebaserc` locally and set the new Firebase project ID.
- Configure the first admin through local Gradle properties or environment variables, not source code:

```properties
SCHOOLMS_BOOTSTRAP_ADMIN_USERNAME=your_admin_username
SCHOOLMS_BOOTSTRAP_ADMIN_PASSWORD=your_private_password
SCHOOLMS_BOOTSTRAP_ADMIN_NAME=Your Name
```

Set the recovery Cloud Function secret as an environment variable named `RECOVERY_SECRET`. Do not put the real value in code.

## Firebase Security

- Enable Firebase Authentication before using the app.
- Give real admin accounts a Firebase custom claim: `admin: true`.
- Firestore writes to sensitive account fields require that admin claim.
- User passwords are stripped before shared user data is synced to Firestore.
- Storage uploads require authentication, path-specific permissions, content type checks, and file-size limits.
- Firebase Hosting uses HTTPS by default. Publish APKs through GitHub Releases or Firebase Hosting downloads, not inside the source commit.

Planned multi-school structure:

```text
schools/{schoolId}/shared_state/schoolhub
schools/{schoolId}/users/{userId}
schools/{schoolId}/students/{studentId}
schools/{schoolId}/teachers/{teacherId}
schools/{schoolId}/attendance/{recordId}
schools/{schoolId}/homework/{homeworkId}
schools/{schoolId}/gallery/{imageId}
```

Planned storage structure:

```text
schools/{schoolId}/gallery/
schools/{schoolId}/homework/
schools/{schoolId}/profiles/
schools/{schoolId}/facilities/
```

Current inherited app features:

- Splash screen
- Role-based login
- Home screen with buttons
- Admin, teacher, and student dashboard flow
- Gallery screen using drawable resources
- Content screen
- RecyclerView-based list screens
- Attendance percentage view
- Homework create and student submission flow with file picker
- Marks and grades
- Student profile and class management
- Facilities, events, notifications, timetable, feedback, and admission enquiry

Scope note:

The original request mixed Android requirements with backend-specific Flask concepts such as Jinja templates, Werkzeug password hashing, app factory pattern, route protection, and authenticated file download routes. Those are not part of a native Android client. This project implements the Android app side only, with local seeded data and Kotlin-side role restrictions.
