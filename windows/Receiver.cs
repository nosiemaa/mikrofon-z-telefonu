using System;
using System.IO.Ports;
using System.Runtime.InteropServices;
using System.Threading;

internal sealed class Playback : IDisposable
{
    [StructLayout(LayoutKind.Sequential, Pack = 2)]
    private struct Format {
        public ushort tag, channels;
        public uint samples, bytesPerSecond;
        public ushort alignment, bits, extra;
    }
    [StructLayout(LayoutKind.Sequential)]
    private struct Header {
        public IntPtr data;
        public uint length, recorded;
        public IntPtr user;
        public uint flags, loops;
        public IntPtr next, reserved;
    }
    [DllImport("winmm.dll")] private static extern uint waveOutOpen(out IntPtr device, uint id, ref Format format, IntPtr callback, IntPtr instance, uint flags);
    [DllImport("winmm.dll")] private static extern uint waveOutPrepareHeader(IntPtr device, IntPtr header, uint size);
    [DllImport("winmm.dll")] private static extern uint waveOutWrite(IntPtr device, IntPtr header, uint size);
    [DllImport("winmm.dll")] private static extern uint waveOutUnprepareHeader(IntPtr device, IntPtr header, uint size);
    [DllImport("winmm.dll")] private static extern uint waveOutReset(IntPtr device);
    [DllImport("winmm.dll")] private static extern uint waveOutClose(IntPtr device);

    public const int FrameSize = 640;
    private readonly IntPtr[] headers = new IntPtr[4], buffers = new IntPtr[4];
    private readonly bool[] prepared = new bool[4], submitted = new bool[4];
    private readonly uint size = (uint)Marshal.SizeOf(typeof(Header));
    private readonly int flagOffset = Marshal.OffsetOf(typeof(Header), "flags").ToInt32();
    private IntPtr device;
    private int current;

    private static void Check(uint code) {
        if (code != 0) throw new InvalidOperationException("Błąd odtwarzania Windows: " + code);
    }
    public Playback() {
        Format format = new Format { tag=1, channels=1, samples=16000, bytesPerSecond=32000, alignment=2, bits=16 };
        Check(waveOutOpen(out device, uint.MaxValue, ref format, IntPtr.Zero, IntPtr.Zero, 0));
        try {
            for (int i=0; i<headers.Length; i++) {
                buffers[i] = Marshal.AllocHGlobal(FrameSize);
                headers[i] = Marshal.AllocHGlobal((int)size);
                Marshal.StructureToPtr(new Header { data=buffers[i], length=FrameSize }, headers[i], false);
                Check(waveOutPrepareHeader(device, headers[i], size));
                prepared[i] = true;
            }
        } catch { Dispose(); throw; }
    }
    public void Play(byte[] audio) {
        IntPtr header = headers[current];
        while (submitted[current] && (Marshal.ReadInt32(header, flagOffset) & 1) == 0) {
            if (Receiver.Stopping) return;
            Thread.Sleep(2);
        }
        Marshal.Copy(audio, 0, buffers[current], FrameSize);
        Check(waveOutWrite(device, header, size));
        submitted[current] = true;
        current = (current + 1) % headers.Length;
    }
    public void Dispose() {
        if (device == IntPtr.Zero) return;
        waveOutReset(device);
        for (int i=0; i<headers.Length; i++) {
            if (prepared[i]) waveOutUnprepareHeader(device, headers[i], size);
            Marshal.FreeHGlobal(headers[i]); Marshal.FreeHGlobal(buffers[i]);
        }
        waveOutClose(device); device = IntPtr.Zero;
    }
}

internal static class Receiver
{
    internal static volatile bool Stopping;
    static int Main(string[] args) {
        if (args.Length == 1 && args[0] == "--test-audio") {
            using (Playback output = new Playback()) {
                for (int i = 0; i < 10; i++) output.Play(new byte[Playback.FrameSize]);
            }
            return 0;
        }
        Console.CancelKeyPress += delegate(object sender, ConsoleCancelEventArgs e) { e.Cancel = true; Stopping = true; };
        Console.WriteLine("Mikrofon z telefonu | Odbiornik Windows");
        try {
            Console.WriteLine("Uruchom aplikację na sparowanym telefonie i wybierz komputer.");
            Console.WriteLine("Dostępne porty: " + string.Join(", ", SerialPort.GetPortNames()));
            Console.Write("Wpisz wychodzący port Bluetooth telefonu (np. COM5): ");
            string portName = (Console.ReadLine() ?? "").Trim().ToUpperInvariant();
            if (!System.Text.RegularExpressions.Regex.IsMatch(portName, "^COM[1-9][0-9]*$"))
                throw new ArgumentException("Sprawdź numer wychodzącego portu Bluetooth w ustawieniach Windows.");
            using (SerialPort port = new SerialPort(portName, 115200))
            using (Playback output = new Playback()) {
                port.ReadTimeout = 500;
                port.Open();
                Console.WriteLine("Odsłuch na domyślnym wyjściu audio. Ctrl+C kończy połączenie.");
                byte[] audio = new byte[Playback.FrameSize];
                int filled = 0, timeouts = 0;
                while (!Stopping) {
                    try {
                        filled += port.Read(audio, filled, audio.Length - filled);
                        timeouts = 0;
                    } catch (TimeoutException) {
                        if (++timeouts >= 20) throw new TimeoutException("Telefon nie przesyła dźwięku. Sprawdź port i uruchom mikrofon ponownie.");
                        continue;
                    }
                    if (filled == audio.Length) { output.Play(audio); filled = 0; }
                }
            }
            return 0;
        } catch (Exception e) {
            Console.WriteLine(e.Message);
            Console.WriteLine("Naciśnij Enter, aby zamknąć."); Console.ReadLine(); return 1;
        }
    }
}
