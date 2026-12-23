# Sovelluskohtaiset R8-säännöt.
# Compose, CameraX, ML Kit ja FileProvider tuovat omat consumer-sääntönsä;
# OpenCV:n JNI-silta säilytetään vision-moduulin consumer-rules.pro:ssa
# (-keep class org.opencv.** { *; }). Ei laajoja package-keeppejä tänne.

# R8:n koodioptimoinnit rikkovat Compose 1.13:n ensimmäisen komposition
# (NPE onAttachedToWindow, release-kaatuminen). Kutistus ja obfuskointi
# toimivat silti — APK-koko ei kärsi merkittävästi.
-dontoptimize