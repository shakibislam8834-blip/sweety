# Photo Enhancer: get the APK (no Android Studio needed)
1. Create a free account at github.com and a new repository.
2. Unzip, and upload everything INSIDE the PhotoEnhancer folder to the repository.
3. Check that .github/workflows/apk.yml was uploaded. If not (hidden folder), use
   Add file > Create new file, name it .github/workflows/apk.yml and paste its contents.
4. Open the Actions tab, choose Build APK, then Run workflow.
5. When it shows a green tick, download PhotoEnhancer-apk, unzip and install app-debug.apk.

In the app, choose **Choose photo** to import an image from the device photo picker.
After creating the portrait, tap **Save to gallery** to save the PNG under
`Pictures/PhotoEnhancer`.
