# Kuromoji IPADIC morphological analyzer & dictionary loaders
-keep class com.atilika.kuromoji.** { *; }
-dontwarn com.atilika.kuromoji.**

# Custom XML-inflated views
-keep class com.furigana.overlay.WeeklyActivityChartView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}
-keep class com.furigana.overlay.BubblePreviewView {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# ML Kit optional platform warnings
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
