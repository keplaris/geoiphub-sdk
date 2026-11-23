using System.Collections.Generic;
using NUnit.Framework;

namespace GeoIPHub.Traffic.Tests
{
    public class JsonTests
    {
        [Test]
        public void ParsesNestedValues()
        {
            var o = Json.ParseObject("{\"a\":1,\"b\":-2.5e1,\"c\":\"x\\\"y\\u00e9\\n\",\"d\":[true,false,null],\"e\":{}}");
            Assert.AreEqual(1L, o["a"]);
            Assert.AreEqual(-25.0, (double)o["b"], 1e-12);
            Assert.AreEqual("x\"y\u00e9\n", o["c"]);
            CollectionAssert.AreEqual(new object[] { true, false, null }, (List<object>)o["d"]);
            Assert.AreEqual(0, ((Dictionary<string, object>)o["e"]).Count);
        }

        [Test]
        public void RejectsBrokenInput()
        {
            Assert.IsNull(Json.Parse(null));
            Assert.IsNull(Json.Parse(""));
            Assert.IsNull(Json.Parse("{"));
            Assert.IsNull(Json.Parse("{\"a\":}"));
            Assert.IsNull(Json.Parse("[1,]"));
            Assert.IsNull(Json.Parse("tru"));
            Assert.IsNull(Json.Parse("{} trailing"));
            Assert.IsNull(Json.Parse("\"\\uZZZZ\""));
            Assert.IsNull(Json.ParseObject("[1]"));
        }

        [Test]
        public void WritesAndReadsBack()
        {
            var map = new Dictionary<string, object>
            {
                { "s", "quote \" slash \\ tab \t ctl \u0001" },
                { "n", 1795000120000L },
                { "d", 0.1 },
                { "b", true },
                { "z", null },
                { "l", new List<object> { "a", 2L } }
            };
            var back = Json.ParseObject(Json.Write(map));
            Assert.AreEqual(map["s"], back["s"]);
            Assert.AreEqual(1795000120000L, back["n"]);
            Assert.AreEqual(0.1, (double)back["d"], 1e-15);
            Assert.AreEqual(true, back["b"]);
            Assert.IsNull(back["z"]);
            CollectionAssert.AreEqual(new object[] { "a", 2L }, (List<object>)back["l"]);
        }

        [Test]
        public void NumbersUseTheInvariantCulture()
        {
            var previous = System.Threading.Thread.CurrentThread.CurrentCulture;
            try
            {
                System.Threading.Thread.CurrentThread.CurrentCulture = new System.Globalization.CultureInfo("de-DE");
                Assert.AreEqual("[1.5]", Json.Write(new List<object> { 1.5 }));
                Assert.AreEqual(1.5, (double)((List<object>)Json.Parse("[1.5]"))[0], 1e-12);
            }
            finally
            {
                System.Threading.Thread.CurrentThread.CurrentCulture = previous;
            }
        }
    }
}
