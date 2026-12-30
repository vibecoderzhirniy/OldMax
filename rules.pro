-keep class ru.maxold.app.MainActivity { *; }

# JNI: класс Opus и его нативные методы не переименовывать и не переносить
-keep class ru.maxold.app.Opus {
    *;
}

# Общее правило: сохранять имена всех классов с нативными методами
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# переносит и переименовывает Bouncy Castle, чтобы не конфликтовать со старым системным
-repackageclasses ru.maxold.x
-allowaccessmodification
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-keep class ru.maxold.app.KeepAliveService { *; }
-keep class ru.maxold.app.WebPicture { *; }
-keep class ru.maxold.app.LegacyTrust { *; }

-keep class ru.maxold.app.Chats$ModernShortcut { *; }
