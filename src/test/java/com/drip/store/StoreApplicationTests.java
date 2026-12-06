package com.drip.store;

import com.drip.store.model.Order;
import com.drip.store.model.Product;
import com.drip.store.repository.OrderRepository;
import com.drip.store.repository.ProductRepository;
import com.drip.store.service.RateLimiter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class StoreApplicationTests {

	@Autowired MockMvc mvc;
	@Autowired ProductRepository products;
	@Autowired OrderRepository orders;
	@Autowired ObjectMapper json;
	@Autowired RateLimiter limiter;
	@Autowired RecordingMailOutbox outbox;

	@TestConfiguration
	static class Mail {
		@Bean @Primary RecordingMailOutbox recordingMailOutbox() {
			return new RecordingMailOutbox();
		}
	}

	Product tee;

	@BeforeEach
	void setUp() {
		limiter.clearAll();
		outbox.sent.clear();
		orders.deleteAll();
		products.deleteAll();
		tee = new Product();
		tee.setName("Test Tee");
		tee.setCategory("Men");
		tee.setPrice(1000);
		tee.setStock(5);
		tee.setSizes("M,L");
		tee = products.save(tee);
	}

	private String checkout(int qty, String delivery, String payment) {
		return """
				{"customerName":"Jane Wanjiku","phone":"0712 345 678","deliveryMethod":"%s",
				 "town":"Nairobi","address":"Moi Avenue","paymentMethod":"%s",
				 "items":[{"productId":%d,"qty":%d,"size":"M","price":1}]}
				""".formatted(delivery, payment, tee.getId(), qty);
	}

	private String adminToken() throws Exception {
		String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"email\":\"admin@test.local\",\"password\":\"admin12345\"}"))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return json.readTree(res).path("token").asText();
	}

	@Test
	void checkoutPricesItemsOnTheServerAndReservesStock() throws Exception {
		String res = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
						.content(checkout(2, "NAIROBI", "COD")))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.subtotal").value(2000.0))
				.andExpect(jsonPath("$.deliveryFee").value(250.0))
				.andExpect(jsonPath("$.total").value(2250.0))
				.andExpect(jsonPath("$.phone").value("254712345678"))
				.andReturn().getResponse().getContentAsString();
		assertThat(json.readTree(res).path("orderNumber").asText()).startsWith("DRP-");
		assertThat(products.findById(tee.getId()).orElseThrow().getStock()).isEqualTo(3);
	}

	@Test
	void checkoutRefusesMoreThanIsInStock() throws Exception {
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(checkout(6, "NAIROBI", "COD")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.error").value("Only 5 left of Test Tee. Please reduce the quantity."));
	}

	@Test
	void payOnDeliveryIsNotOfferedForCountrywideCourier() throws Exception {
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
						.content(checkout(1, "COUNTRYWIDE", "COD").replace("\"town\"", "\"county\":\"Kisumu\",\"town\"")))
				.andExpect(status().isBadRequest());
	}

	@Test
	void shopperCanCancelAndStockReturns() throws Exception {
		String res = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(checkout(2, "PICKUP", "COD")))
				.andReturn().getResponse().getContentAsString();
		String token = json.readTree(res).path("publicToken").asText();
		mvc.perform(post("/api/orders/track/" + token + "/cancel")).andExpect(jsonPath("$.status").value("CANCELLED"));
		assertThat(products.findById(tee.getId()).orElseThrow().getStock()).isEqualTo(5);
	}

	@Test
	void adminEndpointsAreProtected() throws Exception {
		mvc.perform(get("/api/admin/orders")).andExpect(status().isUnauthorized());

		String res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
						.content("{\"firstName\":\"Sam\",\"email\":\"sam@test.local\",\"password\":\"password123\"}"))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		String shopper = json.readTree(res).path("token").asText();
		mvc.perform(get("/api/admin/orders").header("Authorization", "Bearer " + shopper)).andExpect(status().isForbidden());
		mvc.perform(delete("/api/admin/products/" + tee.getId()).header("Authorization", "Bearer " + shopper))
				.andExpect(status().isForbidden());

		mvc.perform(get("/api/admin/customers").header("Authorization", "Bearer " + adminToken()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].password").doesNotExist());
	}

	@Test
	void publicCatalogueHidesInactiveProducts() throws Exception {
		tee.setActive(false);
		products.save(tee);
		mvc.perform(get("/api/products")).andExpect(jsonPath("$.length()").value(0));
		mvc.perform(get("/api/products/" + tee.getId())).andExpect(status().isNotFound());
	}

	@Test
	void mpesaCallbackMarksTheOrderPaid() throws Exception {
		String res = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(checkout(1, "PICKUP", "MPESA")))
				.andReturn().getResponse().getContentAsString();
		JsonNode created = json.readTree(res);
		Order order = orders.findById(created.path("id").asLong()).orElseThrow();
		order.setMpesaCheckoutRequestId("ws_CO_123");
		order.setPaymentStatus(Order.PAYMENT_PENDING);
		orders.save(order);

		String callback = """
				{"Body":{"stkCallback":{"MerchantRequestID":"1","CheckoutRequestID":"ws_CO_123","ResultCode":0,
				"ResultDesc":"The service request is processed successfully.","CallbackMetadata":{"Item":[
				{"Name":"Amount","Value":1000},{"Name":"MpesaReceiptNumber","Value":"SAB1CD2EF3"},
				{"Name":"PhoneNumber","Value":254712345678}]}}}}
				""";
		mvc.perform(post("/api/payments/mpesa/callback/wrong").contentType(MediaType.APPLICATION_JSON).content(callback))
				.andExpect(status().isNotFound());
		mvc.perform(post("/api/payments/mpesa/callback/test-callback").contentType(MediaType.APPLICATION_JSON).content(callback))
				.andExpect(status().isOk());

		Order paid = orders.findById(order.getId()).orElseThrow();
		assertThat(paid.getPaymentStatus()).isEqualTo(Order.PAID);
		assertThat(paid.getMpesaReceipt()).isEqualTo("SAB1CD2EF3");
		assertThat(paid.getStatus()).isEqualTo(Order.CONFIRMED);
	}

	// ── Emails ─────────────────────────────────────────────────────────────

	@Test
	void placingAnOrderEmailsTheCustomerAndTheShop() throws Exception {
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
						.content(checkout(1, "PICKUP", "COD").replace("\"phone\"", "\"email\":\"jane@test.local\",\"phone\"")))
				.andExpect(status().isCreated());
		var customer = outbox.to("jane@test.local");
		assertThat(customer).hasSize(1);
		assertThat(customer.get(0).from()).isEqualTo("DRIP <shop@test.local>");
		assertThat(customer.get(0).subject()).startsWith("We've received your order DRP-");
		assertThat(customer.get(0).text()).contains("1 x Test Tee (M)").contains("Total: KES 1,000")
				.contains("https://shop.example/order.html?t=");
		var owner = outbox.to("owner@test.local");
		assertThat(owner).hasSize(1);
		assertThat(owner.get(0).subject()).startsWith("New order DRP-");
		assertThat(owner.get(0).text()).contains("Jane Wanjiku, 0712345678");
	}

	@Test
	void shippingAnOrderEmailsTheCustomer() throws Exception {
		String res = mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
						.content(checkout(1, "NAIROBI", "COD").replace("\"phone\"", "\"email\":\"jane@test.local\",\"phone\"")))
				.andReturn().getResponse().getContentAsString();
		long id = json.readTree(res).path("id").asLong();
		mvc.perform(put("/api/admin/orders/" + id).header("Authorization", "Bearer " + adminToken())
						.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SHIPPED\"}"))
				.andExpect(status().isOk());
		assertThat(outbox.to("jane@test.local")).extracting(RecordingMailOutbox.Mail::subject)
				.anyMatch(subject -> subject.endsWith("is on its way"));
	}

	// ── Sign-in protection and password reset ──────────────────────────────

	private String register(String email, String password) throws Exception {
		String res = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
						.content("{\"firstName\":\"Amina\",\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		return json.readTree(res).path("token").asText();
	}

	private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
		return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
	}

	@Test
	void signInIsPausedAfterFiveWrongPasswords() throws Exception {
		register("amina@test.local", "correct-horse");
		for (int i = 0; i < 5; i++) login("amina@test.local", "wrong-guess").andExpect(status().isUnauthorized());
		// Even the right password is refused until the pause ends.
		login("amina@test.local", "correct-horse").andExpect(status().isTooManyRequests());
		// Other accounts are not affected.
		login("admin@test.local", "admin12345").andExpect(status().isOk());
	}

	@Test
	void passwordResetLinkWorksOnceAndSignsOutOldSessions() throws Exception {
		String oldToken = register("brian@test.local", "first-password");

		mvc.perform(post("/api/auth/forgot").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"brian@test.local\"}"))
				.andExpect(status().isOk());
		var mails = outbox.to("brian@test.local");
		assertThat(mails).hasSize(1);
		String text = mails.get(0).text();
		Matcher m = Pattern.compile("account\\.html\\?reset=([A-Za-z0-9_-]+)").matcher(text);
		assertThat(m.find()).isTrue();
		assertThat(text).startsWith("Hello Amina").contains("https://shop.example/account.html?reset=");
		String code = m.group(1);

		String res = mvc.perform(post("/api/auth/reset").contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"%s\",\"password\":\"second-password\"}".formatted(code)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String newToken = json.readTree(res).path("token").asText();

		mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + oldToken)).andExpect(status().isUnauthorized());
		mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + newToken)).andExpect(status().isOk());
		login("brian@test.local", "first-password").andExpect(status().isUnauthorized());
		login("brian@test.local", "second-password").andExpect(status().isOk());

		mvc.perform(post("/api/auth/reset").contentType(MediaType.APPLICATION_JSON)
						.content("{\"token\":\"%s\",\"password\":\"third-password\"}".formatted(code)))
				.andExpect(status().isBadRequest());
	}

	@Test
	void forgotPasswordDoesNotRevealWhoHasAnAccount() throws Exception {
		mvc.perform(post("/api/auth/forgot").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"nobody@test.local\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.startsWith("If an account exists")));
		assertThat(outbox.sent).isEmpty();
	}

	@Test
	void oneDeviceCannotReserveTheWholeShop() throws Exception {
		tee.setStock(100);
		products.save(tee);
		for (int i = 0; i < 10; i++) {
			mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(checkout(1, "PICKUP", "COD")))
					.andExpect(status().isCreated());
		}
		mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content(checkout(1, "PICKUP", "COD")))
				.andExpect(status().isTooManyRequests());
	}

	// ── Search engines ─────────────────────────────────────────────────────

	@Test
	void sitemapListsLiveProducts() throws Exception {
		String xml = mvc.perform(get("/sitemap.xml")).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		assertThat(xml).contains("<loc>https://shop.example/</loc>")
				.contains("<loc>https://shop.example/product.html?id=" + tee.getId() + "&amp;n=test-tee</loc>")
				.contains("shop.html?category=Men")
				.doesNotContain("checkout.html").doesNotContain("admin.html");
	}
}
