package specialgomoku.web;

import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** localhost로 방을 만들어도 다른 기기에서 열리는 초대 링크를 만들 수 있게 이 컴퓨터의 주소를 알려준다. */
@RestController
class LanAddressController {

	@GetMapping("/api/lan-address")
	Map<String, String> lanAddress() {
		// UDP connect는 아무것도 보내지 않고, 바깥으로 나갈 때 쓰는 네트워크 주소만 고른다.
		try (DatagramSocket socket = new DatagramSocket()) {
			socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[] {8, 8, 8, 8}), 53));
			InetAddress address = socket.getLocalAddress();
			if (!address.isAnyLocalAddress() && !address.isLoopbackAddress()) {
				return Map.of("address", address.getHostAddress());
			}
		} catch (Exception ignored) {
			// 네트워크가 없으면 localhost 링크를 그대로 쓴다.
		}
		return Map.of();
	}
}
