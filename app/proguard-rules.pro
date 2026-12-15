# R8 rules for the k24 user app release build.
# Firebase, Play Services Auth and Play Integrity ship their own consumer rules.
# This app uses no reflection on its own classes, so no extra keep rules are
# required. Keep this file for any future @Keep / reflection additions.

# Keep line numbers out of release stack traces and strip logging.
-renamesourcefileattribute SourceFile
