package com.payload.test;

import com.payload.Exceptions;
import com.payload.Session;
import com.payload.pl;
import com.payload.arm.ARMObject;
import com.payload.arm.ARMRequest;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class DisputeTest {

  private static class StubConnection extends HttpURLConnection {
    final ByteArrayOutputStream body = new ByteArrayOutputStream();
    private final JSONObject response;

    StubConnection(URL u, JSONObject response) {
      super(u);
      this.response = response;
    }

    @Override
    public int getResponseCode() {
      return 200;
    }

    @Override
    public InputStream getInputStream() {
      return new ByteArrayInputStream(response.toString().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public OutputStream getOutputStream() {
      return body;
    }

    @Override
    public void disconnect() {}

    @Override
    public boolean usingProxy() {
      return false;
    }

    @Override
    public void connect() {}
  }

  private static class StubRequest<T> extends ARMRequest<T> {
    private final JSONObject response;
    StubConnection conn;

    StubRequest(Class<T> cls, JSONObject response) {
      super(cls, new Session("test_key", "2").apiUrl("https://api.payload.com"));
      this.response = response;
    }

    @Override
    protected HttpURLConnection openConnection(URL url) throws IOException {
      conn = new StubConnection(url, response);
      return conn;
    }

    String path() {
      String path = conn.getURL().getPath();
      String query = conn.getURL().getQuery();
      return query == null ? path : path + "?" + query;
    }
  }

  private static JSONObject obj(String id, String object) {
    return new JSONObject().put("id", id).put("object", object);
  }

  private static <T extends ARMObject> void assertEndpoint(
      Class<T> cls, String object, String endpoint) throws Exceptions.PayloadError {
    StubRequest<T> req = new StubRequest<T>(cls, obj("obj_1", object));
    T result = req.get("obj_1");

    assertEquals("GET", req.conn.getRequestMethod());
    assertEquals(endpoint + "/obj_1", req.path());
    assertTrue(cls.isInstance(result));
    assertEquals(object, ((ARMObject) result).getStr("object"));
  }

  @Test
  public void testObjectEndpoints() throws Exceptions.PayloadError {
    assertEndpoint(pl.Dispute.class, "dispute", "/disputes");
    assertEndpoint(pl.DisputeStage.class, "dispute_stage", "/dispute_stages");
    assertEndpoint(pl.DisputeResponse.class, "dispute_response", "/dispute_responses");
    assertEndpoint(pl.DisputeAttachment.class, "dispute_attachment", "/dispute_attachments");
  }

  @Test
  @SuppressWarnings("unchecked")
  public void testListDisputesByStatus() throws Exceptions.PayloadError {
    JSONObject dispute = obj("dis_1", "dispute")
        .put("status", "open")
        .put("stages", new JSONArray().put(new JSONObject().put("type", "pending")));
    StubRequest<pl.Dispute> req = new StubRequest<pl.Dispute>(
        pl.Dispute.class,
        new JSONObject().put("object", "list").put("values", new JSONArray().put(dispute)));

    List<pl.Dispute> disputes = req.filter_by("status", "open").all();

    assertEquals("/disputes?status=open", req.path());
    assertEquals(1, disputes.size());
    assertEquals("dis_1", disputes.get(0).getStr("id"));
    assertEquals("pending", disputes.get(0).getList("stages").get(0).getStr("type"));
  }

  @Test
  public void testForfeitDisputeViaUpdate() throws Exceptions.PayloadError {
    final StubRequest<pl.Dispute> req = new StubRequest<pl.Dispute>(
        pl.Dispute.class, obj("dis_1", "dispute").put("status", "forfeited"));
    pl.Dispute dispute = new pl.Dispute() {
      @Override
      @SafeVarargs
      public final pl.Dispute update(java.util.Map.Entry<String, Object>... args)
          throws Exceptions.PayloadError {
        return req.update(this, args);
      }
    };
    dispute.set("id", "dis_1").set("status", "open");

    pl.Dispute result = dispute.update(pl.attr("status", "forfeited"));

    assertEquals("PUT", req.conn.getRequestMethod());
    assertEquals("/disputes/dis_1", req.path());
    assertEquals(
        "forfeited",
        new JSONObject(req.conn.body.toString()).getString("status"));
    assertEquals("forfeited", result.getStr("status"));
  }

  @Test
  public void testRespondWithInlineAttachment() throws Exceptions.PayloadError {
    JSONObject attachmentResp = obj("f_1", "dispute_attachment").put("filename", "receipt.pdf");
    StubRequest<pl.DisputeResponse> req = new StubRequest<pl.DisputeResponse>(
        pl.DisputeResponse.class,
        obj("dr_1", "dispute_response")
            .put("dispute_id", "dis_1")
            .put("attachments", new JSONArray().put(attachmentResp)));

    JSONObject attachment = new JSONObject().put(
        "file",
        new JSONObject()
            .put("filename", "receipt.pdf")
            .put("data_uri", "data:application/pdf;base64,JVBERi0xLjQK"));
    pl.DisputeResponse response = new pl.DisputeResponse()
        .set("dispute_id", "dis_1")
        .set("attachments", new JSONArray().put(attachment));

    pl.DisputeResponse created = req.create(response);

    assertEquals("POST", req.conn.getRequestMethod());
    assertEquals("/dispute_responses", req.path());
    JSONObject sent = new JSONObject(req.conn.body.toString());
    assertEquals("dis_1", sent.getString("dispute_id"));
    assertTrue(sent.getJSONArray("attachments").getJSONObject(0)
        .getJSONObject("file").getString("data_uri")
        .startsWith("data:application/pdf;base64,"));
    assertEquals("dr_1", created.getStr("id"));
    assertEquals(
        "receipt.pdf",
        created.getList("attachments", pl.DisputeAttachment.class).get(0).getStr("filename"));
  }
}
