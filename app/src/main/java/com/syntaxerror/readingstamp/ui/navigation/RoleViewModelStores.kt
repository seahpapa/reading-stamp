package com.syntaxerror.readingstamp.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import com.syntaxerror.readingstamp.data.model.UserRole

/**
 * 역할(아이·부모)마다 따로 두는 ViewModel 저장소. 액티비티 범위의 ViewModel이라 화면이 돌아가도 남는다.
 *
 * 역할마다 내비게이션을 새로 만드는데(ReadingStampRoot의 key(role)), 옛 내비게이션은 사라질 때 화면들을 빼지 않아서
 * 그 화면들의 ViewModel(오늘 읽기·상세·설정)이 onCleared를 받지 못하고 녹음 상태를 계속 보거나 재생기·원어민 읽기·글자
 * 인식기를 쥔 채 남았다. 그래서 NavHost에 역할의 저장소를 준다. NavHost는 화면마다의 저장소를 이 안에 두므로(탭을 옮기며
 * 저장해 둔 화면 것까지), 역할이 바뀔 때 [clear]하면 그 역할의 화면 ViewModel이 모두 onCleared를 받는다.
 */
class RoleViewModelStores : ViewModel() {

    private val stores = HashMap<UserRole, ViewModelStore>()

    /** [role]의 저장소. [clear]한 뒤에 부르면 새 저장소다. */
    fun storeFor(role: UserRole): ViewModelStore = stores.getOrPut(role) { ViewModelStore() }

    /** [role]의 저장소를 비우고 버린다. 그 안의 ViewModel이 모두 onCleared를 받는다. */
    fun clear(role: UserRole) {
        stores.remove(role)?.clear()
    }

    // 앱 화면(액티비티)이 끝나면 모든 역할의 ViewModel을 지운다.
    override fun onCleared() {
        stores.values.forEach(ViewModelStore::clear)
        stores.clear()
    }
}
