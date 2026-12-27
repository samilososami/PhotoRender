# PhotoRender privacy

PhotoRender's Android application works without an account or app network access. It does not contain advertising, analytics or remote inference. The application cannot access the internet through the Android INTERNET permission.

**Camera and source images.** When you open capture, camera access is used to preview and save the views you intentionally capture. Existing photos are accessed only through Android's system document picker. PhotoRender creates private working copies, rather than editing the originals. RGB frames, calibration and optional depth are retained in the scan's app-private directory until you delete the scan or uninstall the application.

**Geometry.** Reconstruction uses locally available camera observations, a bundled neural network and on-device algorithms. Intermediate and final model files remain in app-private storage. Exports are sent only to a document provider and location you explicitly choose. The application's backup and device-transfer rules exclude its private data. An exported file is then controlled by the destination you choose.

**Permissions.** Camera is required for live capture. Notification permission allows visible render progress, and a foreground service and bounded partial CPU wake lock support active jobs. PhotoRender does not request broad storage, phone state, location, microphone or network permission.

**Google Play Services for AR.** AR tracking/depth is optional and provided by the system's separately installed Google AR service. Its setup and behavior are governed by its own terms and data practices. You can use the photo-only capture/import path without AR tracking. The absence of PhotoRender's INTERNET permission is not a statement about the network permissions of other apps or system services.

**Deletion.** Removing a scan removes its private working data and models without touching the imported original files or already exported documents. Clearing application storage or uninstalling deletes private projects. Export important work before doing so.

The public PhotoRender website is static and contains no account or tracking functionality of its own. Hosting and GitHub download services have their own access logs and privacy policies.
