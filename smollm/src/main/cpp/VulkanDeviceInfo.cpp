#include <jni.h>
#include <vulkan/vulkan.h>

#include <iomanip>
#include <sstream>
#include <string>
#include <vector>

namespace {

class ScopedVkInstance {
public:
    ScopedVkInstance() = default;
    ~ScopedVkInstance() {
        if (instance_ != VK_NULL_HANDLE) {
            vkDestroyInstance(instance_, nullptr);
        }
    }

    ScopedVkInstance(const ScopedVkInstance&) = delete;
    ScopedVkInstance& operator=(const ScopedVkInstance&) = delete;

    VkInstance* out() { return &instance_; }
    VkInstance get() const { return instance_; }

private:
    VkInstance instance_ = VK_NULL_HANDLE;
};

std::string apiVersionString(uint32_t version) {
    std::ostringstream value;
    value << VK_VERSION_MAJOR(version) << "."
          << VK_VERSION_MINOR(version) << "."
          << VK_VERSION_PATCH(version);
    return value.str();
}

std::string deviceReport(const VkPhysicalDeviceProperties& properties) {
    std::ostringstream value;
    value << (properties.deviceName[0] != '\\0' ? properties.deviceName : "Unnamed Vulkan device")
          << " | vendor=0x" << std::hex << std::setw(4) << std::setfill('0') << properties.vendorID
          << " device=0x" << std::setw(4) << properties.deviceID
          << " driverVersionRaw=0x" << std::setw(8) << properties.driverVersion
          << std::dec
          << " | Vulkan API " << apiVersionString(properties.apiVersion);
    return value.str();
}

} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_jegly_offlineLLM_smollm_SmolLM_getVulkanDeviceInfoNative(JNIEnv* env, jobject /*thiz*/) {
    try {
        ScopedVkInstance instance;

        VkApplicationInfo applicationInfo{};
        applicationInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
        applicationInfo.pApplicationName = "OfflineLLM Enhanced";
        applicationInfo.applicationVersion = 1;
        applicationInfo.pEngineName = "Vulkan device metadata probe";
        applicationInfo.engineVersion = 1;
        applicationInfo.apiVersion = VK_API_VERSION_1_0;

        VkInstanceCreateInfo createInfo{};
        createInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
        createInfo.pApplicationInfo = &applicationInfo;

        const VkResult createResult = vkCreateInstance(&createInfo, nullptr, instance.out());
        if (createResult != VK_SUCCESS || instance.get() == VK_NULL_HANDLE) {
            return env->NewStringUTF("Vulkan physical-device metadata unavailable (instance creation failed).");
        }

        uint32_t deviceCount = 0;
        VkResult result = vkEnumeratePhysicalDevices(instance.get(), &deviceCount, nullptr);
        if (result != VK_SUCCESS || deviceCount == 0 || deviceCount > 32) {
            return env->NewStringUTF("Vulkan physical-device metadata unavailable (no enumerated devices).");
        }

        std::vector<VkPhysicalDevice> devices(deviceCount);
        result = vkEnumeratePhysicalDevices(instance.get(), &deviceCount, devices.data());
        if (result != VK_SUCCESS || deviceCount == 0 || deviceCount > devices.size()) {
            return env->NewStringUTF("Vulkan physical-device metadata unavailable (enumeration failed).");
        }

        std::ostringstream report;
        for (uint32_t index = 0; index < deviceCount; ++index) {
            VkPhysicalDeviceProperties properties{};
            vkGetPhysicalDeviceProperties(devices[index], &properties);
            if (index != 0) report << "\\n";
            report << deviceReport(properties);
        }

        const std::string value = report.str();
        return env->NewStringUTF(value.c_str());
    } catch (...) {
        return env->NewStringUTF("Vulkan physical-device metadata unavailable (native error).");
    }
}
