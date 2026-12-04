using System.Net;
using System.Net.NetworkInformation;
using System.Net.Security;
using System.Net.Sockets;
using System.Security.Authentication;
using System.Security.Cryptography;
using System.Security.Cryptography.X509Certificates;
using System.Text;
using NAudio.Wave;
using QRCoder;

internal static class Program
{
    [STAThread]
    static void Main()
    {
        ApplicationConfiguration.Initialize();
        Application.Run(new Receiver());
    }
}

internal sealed class Receiver : Form
{
    readonly ComboBox addresses = new() { Dock = DockStyle.Fill, DropDownStyle = ComboBoxStyle.DropDownList };
    readonly PictureBox qr = new() { Dock = DockStyle.Fill, SizeMode = PictureBoxSizeMode.Zoom };
    readonly Label status = new() { Dock = DockStyle.Fill, ForeColor = Color.White, TextAlign = ContentAlignment.MiddleCenter };
    readonly CancellationTokenSource closing = new();
    readonly TcpListener server = new(IPAddress.Any, 0);
    readonly string token = Convert.ToHexString(RandomNumberGenerator.GetBytes(16));
    readonly X509Certificate2 certificate;
    int port;

    public Receiver()
    {
        Text = "Mikrofon z telefonu · odbiornik Wi-Fi";
        ClientSize = new Size(440,560);
        MinimumSize = new Size(390,510);
        BackColor = Color.FromArgb(16,19,33);
        Font = new Font("Segoe UI", 11);
        using var key = RSA.Create(2048);
        var req = new CertificateRequest("CN=Mikrofon WiFi",key,HashAlgorithmName.SHA256,RSASignaturePadding.Pkcs1);
        using var temporary = req.CreateSelfSigned(DateTimeOffset.UtcNow.AddMinutes(-5),DateTimeOffset.UtcNow.AddDays(2));
        certificate = new X509Certificate2(temporary.Export(X509ContentType.Pfx));
        var layout = new TableLayoutPanel { Dock = DockStyle.Fill, RowCount = 5, ColumnCount = 1, Padding = new Padding(22) };
        foreach (var height in new[]{46,52,36}) layout.RowStyles.Add(new RowStyle(SizeType.Absolute,height));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent,100));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute,64));
        layout.Controls.Add(new Label { Text = "Mikrofon z telefonu", Font = new Font("Segoe UI",19,FontStyle.Bold),
            ForeColor = Color.FromArgb(165,255,213), Dock = DockStyle.Fill },0,0);
        layout.Controls.Add(new Label { Text = "Na telefonie wybierz „Skanuj kod QR”. Użyj adresu sieci połączonej z telefonem.",
            ForeColor = Color.White, Dock = DockStyle.Fill },0,1);
        layout.Controls.Add(addresses,0,2);
        layout.Controls.Add(qr,0,3);
        layout.Controls.Add(status,0,4);
        Controls.Add(layout);
        addresses.SelectedIndexChanged += (_,_) => ShowCode();
        Shown += async (_,_) => await Listen();
        FormClosing += (_,_) => { closing.Cancel(); server.Stop(); };
        FormClosed += (_,_) => { qr.Image?.Dispose(); certificate.Dispose(); };
    }
    void ShowCode()
    {
        var payload = $"MIC1|{addresses.SelectedItem}|{port}|{certificate.GetCertHashString(HashAlgorithmName.SHA256)}|{token}";
        using var gen = new QRCodeGenerator();
        using var data = gen.CreateQrCode(payload,QRCodeGenerator.ECCLevel.M);
        using var renderer = new PngByteQRCode(data);
        using var bytes = new MemoryStream(renderer.GetGraphic(8));
        using var img = Image.FromStream(bytes);
        var old = qr.Image;
        qr.Image = new Bitmap(img);
        old?.Dispose();
    }
    async Task Listen()
    {
        try {
            server.Start();
            port = ((IPEndPoint)server.LocalEndpoint).Port;
            var ips = NetworkInterface.GetAllNetworkInterfaces()
                .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback)
                .Select(n => n.GetIPProperties()).OrderByDescending(p => p.GatewayAddresses.Any())
                .SelectMany(p => p.UnicastAddresses).Select(u => u.Address)
                .Where(a => a.AddressFamily == AddressFamily.InterNetwork).Distinct();
            foreach (var ip in ips) addresses.Items.Add(ip.ToString());
            if (addresses.Items.Count == 0) { status.Text = "Połącz komputer z siecią i otwórz odbiornik ponownie."; return; }
            addresses.SelectedIndex = 0;
            status.Text = "Oczekiwanie na telefon";
            while (!closing.IsCancellationRequested) {
                using var client = await server.AcceptTcpClientAsync(closing.Token);
                try { await Play(client); if (!closing.IsCancellationRequested) status.Text = "Rozłączono · możesz ponownie zeskanować kod"; }
                catch (Exception ex) when (!closing.IsCancellationRequested) { status.Text = "Sesja zakończona: " + ex.Message; }
            }
        } catch (Exception ex) { if (!closing.IsCancellationRequested) status.Text = ex.Message; }
        finally { server.Stop(); }
    }
    async Task Play(TcpClient client)
    {
        using var secure = new SslStream(client.GetStream(),false);
        using var auth = CancellationTokenSource.CreateLinkedTokenSource(closing.Token);
        auth.CancelAfter(TimeSpan.FromSeconds(8));
        await secure.AuthenticateAsServerAsync(new SslServerAuthenticationOptions {
            ServerCertificate = certificate, EnabledSslProtocols = SslProtocols.Tls12
        },auth.Token);
        var supplied = new byte[32];
        await secure.ReadExactlyAsync(supplied,auth.Token);
        if (!CryptographicOperations.FixedTimeEquals(supplied,Encoding.ASCII.GetBytes(token))) return;
        var buffer = new BufferedWaveProvider(new WaveFormat(16000,16,1)) { DiscardOnBufferOverflow = true };
        using var output = new WaveOutEvent { DesiredLatency = 120 };
        output.Init(buffer);
        output.Play();
        await secure.WriteAsync(new byte[]{1},closing.Token);
        status.Text = "Połączono · odsłuch na komputerze";
        var audio = new byte[4096];
        int n;
        while ((n = await secure.ReadAsync(audio,closing.Token)) != 0) buffer.AddSamples(audio,0,n);
    }
}
