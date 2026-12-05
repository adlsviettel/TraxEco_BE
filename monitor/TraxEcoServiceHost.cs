using System;
using System.Diagnostics;
using System.IO;
using System.ServiceProcess;
using System.Text.RegularExpressions;
using System.Threading;

namespace TraxEcoServiceHost
{
    public class JarWindowsService : ServiceBase
    {
        private readonly string _svcName;
        private readonly int _port;
        private readonly string _jarRelPath;
        private readonly string _xmx;
        private readonly string _logPrefix;
        private readonly string _extraArg;
        private readonly string _rootDir;

        private Process _childProcess;
        private volatile bool _stopping = false;
        private StreamWriter _outWriter;
        private StreamWriter _errWriter;

        public JarWindowsService(string svcName, int port, string jarRelPath, string xmx, string logPrefix, string extraArg)
        {
            _svcName = svcName;
            _port = port;
            _jarRelPath = jarRelPath;
            _xmx = string.IsNullOrEmpty(xmx) ? "512m" : xmx;
            _logPrefix = logPrefix;
            _extraArg = extraArg ?? "";
            _rootDir = AppDomain.CurrentDomain.BaseDirectory.TrimEnd('\\', '/');

            this.ServiceName = svcName;
            this.CanStop = true;
            this.CanPauseAndContinue = false;
            this.AutoLog = true;
        }

        protected override void OnStart(string[] args)
        {
            _stopping = false;
            ThreadPool.QueueUserWorkItem(_ => StartJavaProcess());
        }

        private void StartJavaProcess()
        {
            try
            {
                KillPortIfListening(_port);

                string javaExe = "java.exe";
                string jdk21 = @"C:\Program Files\Java\jdk-21\bin\java.exe";
                if (File.Exists(jdk21))
                {
                    javaExe = jdk21;
                }

                string srcJar = Path.Combine(_rootDir, _jarRelPath);
                string runJar = srcJar;

                if (_jarRelPath.EndsWith(".jar", StringComparison.OrdinalIgnoreCase))
                {
                    string runtimeDir = Path.Combine(_rootDir, "dist-services", "runtime");
                    Directory.CreateDirectory(runtimeDir);
                    runJar = Path.Combine(runtimeDir, Path.GetFileNameWithoutExtension(srcJar) + ".run.jar");
                    if (File.Exists(srcJar))
                    {
                        File.Copy(srcJar, runJar, true);
                    }
                }

                string logsDir = Path.Combine(_rootDir, "logs");
                Directory.CreateDirectory(logsDir);
                string outLog = Path.Combine(logsDir, _logPrefix + ".out.log");
                string errLog = Path.Combine(logsDir, _logPrefix + ".err.log");

                _outWriter = new StreamWriter(new FileStream(outLog, FileMode.Append, FileAccess.Write, FileShare.ReadWrite)) { AutoFlush = true };
                _errWriter = new StreamWriter(new FileStream(errLog, FileMode.Append, FileAccess.Write, FileShare.ReadWrite)) { AutoFlush = true };

                string portArg = (_port > 0 && _port != 8099) ? ("-Dserver.port=" + _port + " ") : "";
                string arguments = string.Format("-Xms128m -Xmx{0} -Dfile.encoding=UTF-8 -Djava.net.preferIPv4Stack=true -Djava.net.preferIPv6Addresses=false {1}-jar \"{2}\" {3}", _xmx, portArg, runJar, _extraArg).Trim();

                ProcessStartInfo psi = new ProcessStartInfo
                {
                    FileName = javaExe,
                    Arguments = arguments,
                    WorkingDirectory = _rootDir,
                    UseShellExecute = false,
                    CreateNoWindow = true,
                    RedirectStandardOutput = true,
                    RedirectStandardError = true
                };

                _childProcess = new Process { StartInfo = psi, EnableRaisingEvents = true };
                _childProcess.OutputDataReceived += (s, e) => { if (e.Data != null && _outWriter != null) { try { _outWriter.WriteLine(e.Data); } catch { } } };
                _childProcess.ErrorDataReceived += (s, e) => { if (e.Data != null && _errWriter != null) { try { _errWriter.WriteLine(e.Data); } catch { } } };

                _childProcess.Start();
                _childProcess.BeginOutputReadLine();
                _childProcess.BeginErrorReadLine();
            }
            catch (Exception ex)
            {
                try
                {
                    string errFile = Path.Combine(_rootDir, "logs", _logPrefix + ".service-error.log");
                    File.AppendAllText(errFile, DateTime.Now.ToString("s") + " OnStart Error: " + ex + Environment.NewLine);
                }
                catch { }
            }
        }

        protected override void OnStop()
        {
            _stopping = true;
            try
            {
                if (_childProcess != null && !_childProcess.HasExited)
                {
                    _childProcess.Kill();
                    _childProcess.WaitForExit(3000);
                }
            }
            catch { }

            KillPortIfListening(_port);

            try { if (_outWriter != null) _outWriter.Close(); } catch { }
            try { if (_errWriter != null) _errWriter.Close(); } catch { }
        }

        private void KillPortIfListening(int port)
        {
            if (port <= 0) return;
            try
            {
                Process p = new Process();
                p.StartInfo.FileName = "cmd.exe";
                p.StartInfo.Arguments = "/c netstat -ano";
                p.StartInfo.UseShellExecute = false;
                p.StartInfo.RedirectStandardOutput = true;
                p.StartInfo.CreateNoWindow = true;
                p.Start();
                string output = p.StandardOutput.ReadToEnd();
                p.WaitForExit(3000);

                Regex rx = new Regex(@"^TCP\s+\S+:" + port + @"\s+\S+\s+LISTENING\s+(\d+)$", RegexOptions.IgnoreCase | RegexOptions.Multiline);
                foreach (Match m in rx.Matches(output))
                {
                    int pid;
                    if (int.TryParse(m.Groups[1].Value.Trim(), out pid) && pid > 0)
                    {
                        try
                        {
                            Process proc = Process.GetProcessById(pid);
                            proc.Kill();
                            proc.WaitForExit(3000);
                        }
                        catch { }
                    }
                }
                Thread.Sleep(250);
            }
            catch { }
        }

        public static void Main(string[] args)
        {
            string svcName = args.Length > 0 ? args[0] : "TraxEco-Monitor";
            int port = args.Length > 1 ? int.Parse(args[1]) : 8099;
            string jarRelPath = args.Length > 2 ? args[2] : "traxeco-service-manager.jar";
            string xmx = args.Length > 3 ? args[3] : "256m";
            string logPrefix = args.Length > 4 ? args[4] : "traxeco-monitor";
            string extraArg = args.Length > 5 ? args[5] : "";

            ServiceBase.Run(new JarWindowsService(svcName, port, jarRelPath, xmx, logPrefix, extraArg));
        }
    }
}
