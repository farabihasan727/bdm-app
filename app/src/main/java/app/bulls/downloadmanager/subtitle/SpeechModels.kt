package app.bulls.downloadmanager.subtitle

/** One file of a model. Models from the same project are on several servers, so a second address can stand in. */
class ModelFile(val name: String, val bytes: Long, val sha256: String?, vararg val addresses: String, val label: String = "The AI model")

private const val HUGGING_FACE = "https://huggingface.co"
private const val SENSE = "$HUGGING_FACE/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main"
private const val SENSE_COPY = "$HUGGING_FACE/ngpaopao/paopao-clip-sherpa-onnx/resolve/main"
private const val WHISPER_BASE = "$HUGGING_FACE/csukuangfj/sherpa-onnx-whisper-base/resolve/main"
private const val WHISPER_SMALL = "$HUGGING_FACE/csukuangfj/sherpa-onnx-whisper-small/resolve/main"

/** The speech models. They are downloaded once, when they are needed for the first time, and never ship in the APK. */
enum class SpeechModel(val label: String, val files: List<ModelFile>) {
    SENSE_VOICE(
        "SenseVoice",
        listOf(
            ModelFile(
                "sense-voice.int8.onnx", 239_233_841, "c71f0ce00bec95b07744e116345e33d8cbbe08cef896382cf907bf4b51a2cd51",
                "$SENSE/model.int8.onnx", "$SENSE_COPY/model.int8.onnx",
            ),
            ModelFile(
                "sense-voice-tokens.txt", 315_894, "f449eb28dc567533d7fa59be34e2abca8784f771850c78a47fb731a31429a1dc",
                "$SENSE/tokens.txt", "$SENSE_COPY/tokens.txt",
            ),
        ),
    ),
    WHISPER(
        "Whisper Base",
        listOf(
            ModelFile(
                "whisper-base-encoder.int8.onnx", 29_120_534, "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11",
                "$WHISPER_BASE/base-encoder.int8.onnx",
            ),
            ModelFile(
                "whisper-base-decoder.int8.onnx", 130_672_026, "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d",
                "$WHISPER_BASE/base-decoder.int8.onnx",
            ),
            ModelFile(
                "whisper-base-tokens.txt", 816_730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
                "$WHISPER_BASE/base-tokens.txt",
            ),
        ),
    ),

    /** Understands every language here and writes it down in English. The small model is much better at that than base. */
    WHISPER_ENGLISH(
        "Whisper Small",
        listOf(
            ModelFile(
                "whisper-small-encoder.int8.onnx", 112_442_483, "4cbe7b22fa9026b843b60a68640c747de05bafb1a11b57edc0e66c232d9f33a9",
                "$WHISPER_SMALL/small-encoder.int8.onnx",
            ),
            ModelFile(
                "whisper-small-decoder.int8.onnx", 262_226_114, "acad50b5c782696e91b55914cc5ab4f756f1532f76e22aa6fc615f39fb69a8ee",
                "$WHISPER_SMALL/small-decoder.int8.onnx",
            ),
            // The same file as the one of the base model.
            ModelFile(
                "whisper-base-tokens.txt", 816_730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126",
                "$WHISPER_SMALL/small-tokens.txt", "$WHISPER_BASE/base-tokens.txt",
            ),
        ),
    );

    companion object {
        /** Finds the parts with a voice. Every model needs it. */
        val VOICE_DETECTOR = ModelFile(
            "silero-vad.onnx", 643_854, "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6",
            "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
        )
    }
}

/**
 * What is spoken in the video. SenseVoice is faster and better, but knows only four of these languages. It would write
 * nonsense for the others instead of saying so, which is why "Auto-detect" uses Whisper.
 */
enum class SpokenLanguage(val code: String, val label: String, val model: SpeechModel) {
    AUTO("", "Auto-detect", SpeechModel.WHISPER),
    JAPANESE("ja", "Japanese", SpeechModel.SENSE_VOICE),
    ENGLISH("en", "English", SpeechModel.SENSE_VOICE),
    KOREAN("ko", "Korean", SpeechModel.SENSE_VOICE),
    CHINESE("zh", "Chinese", SpeechModel.SENSE_VOICE),
    HINDI("hi", "Hindi", SpeechModel.WHISPER),
    URDU("ur", "Urdu", SpeechModel.WHISPER),
    ARABIC("ar", "Arabic", SpeechModel.WHISPER),
    TAMIL("ta", "Tamil", SpeechModel.WHISPER),
    TURKISH("tr", "Turkish", SpeechModel.WHISPER),
    SPANISH("es", "Spanish", SpeechModel.WHISPER),
    FRENCH("fr", "French", SpeechModel.WHISPER),
    GERMAN("de", "German", SpeechModel.WHISPER),
    ITALIAN("it", "Italian", SpeechModel.WHISPER),
    PORTUGUESE("pt", "Portuguese", SpeechModel.WHISPER),
    RUSSIAN("ru", "Russian", SpeechModel.WHISPER),
    INDONESIAN("id", "Indonesian", SpeechModel.WHISPER),
    THAI("th", "Thai", SpeechModel.WHISPER),
    VIETNAMESE("vi", "Vietnamese", SpeechModel.WHISPER),
}

enum class TargetLanguage(val label: String) {
    AS_SPOKEN("As spoken"),
    ENGLISH("English");

    /** Which model does the work: writing down what is said, or translating it into English while listening. */
    fun modelFor(spoken: SpokenLanguage): SpeechModel =
        if (this == ENGLISH && spoken != SpokenLanguage.ENGLISH) SpeechModel.WHISPER_ENGLISH else spoken.model
}
