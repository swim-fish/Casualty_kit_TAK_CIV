// Reference reader, merger and writer of the CasualtyKit merged card (<__casualtykit_crdt v="2">)
// in C# 7.3, for .NET Framework 4.8 (WinTAK) and later. No dependency outside the base library.
// It gives the results in ../vectors/vectors.json. The rules are in ../INTEGRATION.md and
// ../../COT-SPEC.md. It covers the format only: what to show and how to edit are not in it.
using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text;
using System.Xml;

namespace CasualtyKit.Interop
{
    /// <summary>One edit: a device and its counter on this card.</summary>
    public sealed class Dot : IComparable<Dot>
    {
        public readonly string Device;
        public readonly long N;
        public Dot(string device, long n) { Device = device; N = n; }

        public static Dot Parse(string s)
        {
            int i = s == null ? -1 : s.LastIndexOf(':');
            long n;
            if (i <= 0 || s.IndexOf(':') != i || s.IndexOf(' ') >= 0) return null;
            if (!long.TryParse(s.Substring(i + 1), NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out n) || n < 1) return null;
            return new Dot(s.Substring(0, i), n);
        }

        // The counter is compared as a number: 9 comes before 10.
        public int CompareTo(Dot o)
        {
            int c = string.CompareOrdinal(Device, o.Device);
            return c != 0 ? c : N.CompareTo(o.N);
        }
        public override string ToString() { return Device + ":" + N.ToString(CultureInfo.InvariantCulture); }
    }

    /// <summary>One value of a field.</summary>
    public sealed class FieldValue
    {
        public Dot Dot; public long Time; public string Value = ""; public string Over = "";
        public string Canonical() { return Dot + "|" + Card.Num(Time) + "|" + Card.Num(Value.Length) + ":" + Value + "|" + Over; }
    }

    /// <summary>Any other element of the card. Unknown kinds are records too.</summary>
    public sealed class Record
    {
        public Dot Dot; public string Kind; public long Time;
        public SortedDictionary<string, string> Attrs = new SortedDictionary<string, string>(StringComparer.Ordinal);

        public string Canonical() { return Canonical(Dot); }
        string Canonical(Dot dot)
        {
            var sb = new StringBuilder();
            sb.Append(dot == null ? "-" : dot.ToString()).Append('|').Append(Kind).Append('|').Append(Card.Num(Time));
            // string.Length counts UTF-16 code units, as the plugin does.
            foreach (var a in Attrs)
                sb.Append('|').Append(Card.Num(a.Key.Length)).Append(':').Append(a.Key)
                  .Append('=').Append(Card.Num(a.Value.Length)).Append(':').Append(a.Value);
            return sb.ToString();
        }
        public string Id() { return Dot != null ? Dot.ToString() : "x" + Card.Sha256(Canonical(null)).Substring(0, 16); }
    }

    public sealed class Card
    {
        public const string Detail = "__casualtykit_crdt";
        public const int Schema = 2;

        public readonly string Uid;
        public long Rev0;
        public readonly SortedDictionary<string, long> Seen = new SortedDictionary<string, long>(StringComparer.Ordinal);
        public readonly SortedDictionary<string, string> Callsigns = new SortedDictionary<string, string>(StringComparer.Ordinal);
        public readonly SortedDictionary<string, SortedDictionary<Dot, FieldValue>> Fields =
            new SortedDictionary<string, SortedDictionary<Dot, FieldValue>>(StringComparer.Ordinal);
        public readonly SortedDictionary<string, Record> Records = new SortedDictionary<string, Record>(StringComparer.Ordinal);

        public Card(string uid) { Uid = uid; }

        // ------------------------------------------------------------ read

        /// <summary>
        /// The card in a CoT event, or null when it has none that this code can read. After null,
        /// neither merge the event nor send it on.
        /// </summary>
        public static Card FromEvent(string xml)
        {
            var doc = new XmlDocument { XmlResolver = null };
            var settings = new XmlReaderSettings { DtdProcessing = DtdProcessing.Prohibit, XmlResolver = null };
            using (var r = XmlReader.Create(new StringReader(xml), settings)) doc.Load(r);
            var root = doc.DocumentElement.SelectSingleNode("detail/" + Detail) as XmlElement;
            if (root == null) return null;
            Card c = Read(root);
            return c == null || c.Uid != doc.DocumentElement.GetAttribute("uid") ? null : c;
        }

        public static Card Read(XmlElement root)
        {
            int v;
            if (!int.TryParse(root.GetAttribute("v").Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out v) || v > Schema) return null;
            if (root.GetAttribute("uid").Length == 0) return null;
            var c = new Card(root.GetAttribute("uid")) { Rev0 = Math.Max(0, Long(root, "rev0")) };
            foreach (XmlElement x in root.ChildNodes.OfType<XmlElement>())
            {
                if (x.Name == "vv")
                {
                    foreach (XmlElement d in x.ChildNodes.OfType<XmlElement>())
                    {
                        long n = Long(d, "n");
                        if (d.GetAttribute("id").Length == 0 || n <= 0) continue;
                        c.SawUpTo(d.GetAttribute("id"), n);
                        c.Name(d.GetAttribute("id"), d.GetAttribute("cs"));
                    }
                }
                else if (x.Name == "f")
                {
                    Dot dot = Dot.Parse(x.GetAttribute("d"));
                    if (dot == null || x.GetAttribute("n").Length == 0) continue;
                    c.Put(x.GetAttribute("n"), new FieldValue { Dot = dot, Time = Long(x, "t"), Value = x.GetAttribute("v"), Over = x.GetAttribute("over") });
                }
                else
                {
                    Dot dot = x.HasAttribute("d") ? Dot.Parse(x.GetAttribute("d")) : null;
                    if (x.HasAttribute("d") && dot == null) continue;
                    if (!PlainNames(x)) return null;
                    var e = new Record { Dot = dot, Kind = x.Name, Time = Long(x, "t") };
                    foreach (XmlAttribute a in x.Attributes) if (a.Name != "d" && a.Name != "t") e.Attrs[a.Name] = a.Value;
                    c.Put(e);
                }
            }
            // A card has always seen its own content.
            foreach (Record e in c.Records.Values) if (e.Dot != null) c.SawUpTo(e.Dot.Device, e.Dot.N);
            foreach (var f in c.Fields.Values) foreach (Dot d in f.Keys) c.SawUpTo(d.Device, d.N);
            return c;
        }

        // CasualtyKit writes no namespaces. A record with one cannot be written back the same, and leaving
        // it out would change the card, so the whole card is refused, like one of a higher version.
        static bool PlainNames(XmlElement x)
        {
            return x.Name.IndexOf(':') < 0
                && x.Attributes.OfType<XmlAttribute>().All(a => a.Name.IndexOf(':') < 0 && a.Name != "xmlns");
        }

        // ------------------------------------------------------------ merge

        public static Card Merge(Card a, Card b)
        {
            if (a.Uid != b.Uid) throw new ArgumentException("different cards");
            var o = new Card(a.Uid) { Rev0 = Math.Max(a.Rev0, b.Rev0) };
            foreach (Card c in new[] { a, b })
            {
                foreach (var e in c.Seen) o.SawUpTo(e.Key, e.Value);
                foreach (var e in c.Callsigns) o.Name(e.Key, e.Value);
                foreach (Record e in c.Records.Values) o.Put(e);
            }
            foreach (string name in a.Fields.Keys.Union(b.Fields.Keys))
            {
                o.Keep(name, a, b);
                o.Keep(name, b, a);
            }
            return o;
        }

        // A value stays when the other card holds it too, or has not seen it yet.
        void Keep(string name, Card from, Card other)
        {
            SortedDictionary<Dot, FieldValue> mine, theirs;
            if (!from.Fields.TryGetValue(name, out mine)) return;
            other.Fields.TryGetValue(name, out theirs);
            foreach (FieldValue v in mine.Values)
                if ((theirs != null && theirs.ContainsKey(v.Dot)) || !other.HasSeen(v.Dot)) Put(name, v);
        }

        public bool HasSeen(Dot d) { long n; return Seen.TryGetValue(d.Device, out n) && n >= d.N; }
        void SawUpTo(string device, long n) { long old; if (!Seen.TryGetValue(device, out old) || old < n) Seen[device] = n; }
        void Name(string device, string cs)
        {
            string old;
            if (!Seen.ContainsKey(device) || string.IsNullOrEmpty(cs)) return;
            if (!Callsigns.TryGetValue(device, out old) || string.CompareOrdinal(old, cs) < 0) Callsigns[device] = cs;
        }
        void Put(Record e)
        {
            Record old;
            string id = e.Id();
            if (!Records.TryGetValue(id, out old) || string.CompareOrdinal(Sha256(e.Canonical()), Sha256(old.Canonical())) < 0) Records[id] = e;
        }
        void Put(string field, FieldValue v)
        {
            SortedDictionary<Dot, FieldValue> m;
            FieldValue old;
            if (!Fields.TryGetValue(field, out m)) Fields[field] = m = new SortedDictionary<Dot, FieldValue>();
            if (!m.TryGetValue(v.Dot, out old) || string.CompareOrdinal(Sha256(v.Canonical()), Sha256(old.Canonical())) < 0) m[v.Dot] = v;
        }

        // ------------------------------------------------------------ compare

        /// <summary>Wraps on overflow as the plugin's does; Sum() would throw on a card with absurd counters.</summary>
        public long Revision()
        {
            long r = Rev0;
            foreach (long n in Seen.Values) r = unchecked(r + n);
            return r;
        }

        /// <summary>The same text on every device that holds the same card.</summary>
        public string Canonical()
        {
            var sb = new StringBuilder(Uid).Append('\n').Append("rev ").Append(Num(Rev0)).Append('\n');
            foreach (var e in Seen) sb.Append("vv ").Append(e.Key).Append(' ').Append(Num(e.Value)).Append('\n');
            foreach (var e in Callsigns) sb.Append("cs ").Append(e.Key).Append(' ').Append(e.Value).Append('\n');
            foreach (var f in Fields) foreach (FieldValue v in f.Value.Values) sb.Append("f ").Append(f.Key).Append(' ').Append(v.Canonical()).Append('\n');
            foreach (var e in Records) sb.Append("e ").Append(e.Key).Append(' ').Append(e.Value.Canonical()).Append('\n');
            return sb.ToString();
        }

        /// <summary>The card's state in a digest.</summary>
        public int State() { return unchecked((int)Hash32(Uid + "\n" + Canonical())); }

        /// <summary>The h attribute of a digest over n buckets (a power of two, 16 to 1024).</summary>
        public static string DigestHex(IEnumerable<Card> cards, int n)
        {
            var sum = new uint[n];
            foreach (Card c in cards)
                unchecked { sum[Hash32(c.Uid) & (uint)(n - 1)] += Hash32(c.Uid + "#" + c.State().ToString(CultureInfo.InvariantCulture)); }
            return string.Concat(sum.Select(s => ((s ^ (s >> 16)) & 0xffff).ToString("x4", CultureInfo.InvariantCulture)));
        }

        // ------------------------------------------------------------ write

        /// <summary>The card as a detail element of <paramref name="doc"/>. The writer must escape line breaks in attributes.</summary>
        public XmlElement ToElement(XmlDocument doc)
        {
            XmlElement root = doc.CreateElement(Detail), vv = doc.CreateElement("vv");
            root.SetAttribute("v", Num(Schema));
            root.SetAttribute("uid", Uid);
            if (Rev0 > 0) root.SetAttribute("rev0", Num(Rev0));
            root.AppendChild(vv);
            foreach (var e in Seen)
            {
                XmlElement d = doc.CreateElement("d");
                d.SetAttribute("id", e.Key); d.SetAttribute("n", Num(e.Value));
                if (Callsigns.ContainsKey(e.Key)) d.SetAttribute("cs", Callsigns[e.Key]);
                vv.AppendChild(d);
            }
            foreach (var f in Fields) foreach (FieldValue v in f.Value.Values)
            {
                XmlElement x = doc.CreateElement("f");
                x.SetAttribute("n", f.Key); x.SetAttribute("d", v.Dot.ToString());
                x.SetAttribute("t", Num(v.Time)); x.SetAttribute("v", v.Value);
                if (v.Over.Length > 0) x.SetAttribute("over", v.Over);
                root.AppendChild(x);
            }
            foreach (Record e in Records.Values)
            {
                XmlElement x = doc.CreateElement(e.Kind);
                if (e.Dot != null) x.SetAttribute("d", e.Dot.ToString());
                x.SetAttribute("t", Num(e.Time));
                foreach (var a in e.Attrs) x.SetAttribute(a.Key, a.Value);
                root.AppendChild(x);
            }
            return root;
        }

        // ------------------------------------------------------------ helpers

        internal static string Num(long n) { return n.ToString(CultureInfo.InvariantCulture); }
        static long Long(XmlElement e, string name)
        {
            long n;
            return long.TryParse(e.GetAttribute(name).Trim(), NumberStyles.AllowLeadingSign, CultureInfo.InvariantCulture, out n) ? n : 0;
        }
        static byte[] Hash(string s) { using (var h = SHA256.Create()) return h.ComputeHash(new UTF8Encoding(false).GetBytes(s)); }
        internal static string Sha256(string s) { return string.Concat(Hash(s).Select(b => b.ToString("x2", CultureInfo.InvariantCulture))); }
        internal static uint Hash32(string s) { byte[] b = Hash(s); return (uint)b[0] << 24 | (uint)b[1] << 16 | (uint)b[2] << 8 | b[3]; }
    }
}
