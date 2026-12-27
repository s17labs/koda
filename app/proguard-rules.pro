# Koda release shrinking rules.
# Activities, custom views and dialogs are referenced from the manifest
# and layouts, so R8 keeps them without explicit rules. Add keep rules
# here only for reflection or JNI entry points, of which Koda has none.
