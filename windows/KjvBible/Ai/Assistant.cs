using System.Runtime.CompilerServices;
using System.Text;
using KjvBible.Core;
using KjvBible.Platform;
using LLama;
using LLama.Common;
using LLama.Native;
using LLama.Sampling;

namespace KjvBible.Ai;

/// <summary>Runs a downloaded model on this PC: on the graphics card where there is one it can use, else on the processor.</summary>
public sealed class Assistant : IDisposable
{
    private readonly SemaphoreSlim _busy = new(1);
    private LLamaWeights? _weights;
    private ModelParams? _settings;

    public AiModel? Loaded { get; private set; }

    static Assistant() => NativeLibraryConfig.All.WithVulkan().WithAutoFallback();

    public async Task Load(AiModel model)
    {
        await _busy.WaitAsync();
        try
        {
            if (Loaded == model) return;
            Unload();
            await Task.Run(() =>
            {
                try
                {
                    Open(model, gpuLayers: 99);
                }
                catch (Exception e)
                {
                    AppFolders.Log("Graphics card", e);
                    Open(model, gpuLayers: 0);
                }
            });
            Loaded = model;
        }
        finally
        {
            _busy.Release();
        }
    }

    private void Open(AiModel model, int gpuLayers)
    {
        _settings = new ModelParams(model.File) { ContextSize = 6144, GpuLayerCount = gpuLayers, BatchSize = 512 };
        _weights = LLamaWeights.LoadFromFile(_settings);
        using var trial = _weights.CreateContext(_settings); // fails here, not at the first question, when the card has too little memory
    }

    /// <summary>The answer as it grows.</summary>
    public async IAsyncEnumerable<string> Ask(string question, string context, IEnumerable<(string Question, string Answer)> history,
        [EnumeratorCancellation] CancellationToken stop)
    {
        await _busy.WaitAsync(stop);
        try
        {
            if (_weights == null || _settings == null) throw new InvalidOperationException("No model is loaded.");
            var executor = new StatelessExecutor(_weights, _settings);
            using var sampling = new DefaultSamplingPipeline { Temperature = 0.4f, TopP = 0.9f, TopK = 40 };
            var options = new InferenceParams { MaxTokens = 700, AntiPrompts = ["<|im_end|>", "<|im_start|>"], SamplingPipeline = sampling };
            var answer = new StringBuilder();
            await foreach (var piece in executor.InferAsync(Prompt(question, context, history), options, stop))
            {
                answer.Append(piece);
                yield return Clean(answer.ToString());
            }
        }
        finally
        {
            _busy.Release();
        }
    }

    private static string Prompt(string question, string context, IEnumerable<(string Question, string Answer)> history)
    {
        var b = new StringBuilder();
        void Say(string who, string text) => b.Append("<|im_start|>").Append(who).Append('\n').Append(text.Replace("<|im_", "<| im_")).Append("<|im_end|>\n");
        Say("system", Grounder.SystemPrompt);
        foreach (var (q, a) in history.TakeLast(2))
        {
            Say("user", q);
            Say("assistant", a);
        }
        Say("user", context.Length == 0 ? question : $"{context}\n\nQuestion: {question}");
        // An empty thinking block makes these models answer at once.
        return b.Append("<|im_start|>assistant\n<think>\n\n</think>\n\n").ToString();
    }

    private static string Clean(string text)
    {
        var end = text.LastIndexOf("</think>", StringComparison.Ordinal);
        if (end >= 0) text = text[(end + 8)..];
        else if (text.TrimStart().StartsWith("<think>")) return "";
        var tag = text.IndexOf("<|im_", StringComparison.Ordinal);
        return (tag >= 0 ? text[..tag] : text).Trim();
    }

    public void Unload()
    {
        _weights?.Dispose();
        _weights = null;
        Loaded = null;
    }

    public void Dispose() => Unload();
}
