// Modified in worstpossibleuserlol/OfflineLLM; derived from https://github.com/jegly/OfflineLLM under Apache-2.0.
# Keep native methods
-keepclasseswithmembernames class com.worstpossibleuserlol.offlinellm.smollm.** {
    native <methods>;
}
-keep class com.worstpossibleuserlol.offlinellm.smollm.SmolLM { *; }
-keep class com.worstpossibleuserlol.offlinellm.smollm.GGUFReader { *; }
