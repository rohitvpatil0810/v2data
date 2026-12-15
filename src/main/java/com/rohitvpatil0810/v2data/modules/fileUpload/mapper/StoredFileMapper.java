package com.rohitvpatil0810.v2data.modules.fileUpload.mapper;

import com.rohitvpatil0810.v2data.modules.fileUpload.dto.FileSignedUrlResponse;
import com.rohitvpatil0810.v2data.modules.fileUpload.dto.FileUploadResponse;
import com.rohitvpatil0810.v2data.modules.fileUpload.entity.StoredFile;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface StoredFileMapper {

    // signedURL is populated by FileUploadService after mapping.
    @Mapping(target = "signedURL", ignore = true)
    FileUploadResponse toFileUploadResponse(StoredFile storedFile);

    @Mapping(target = "signedURL", ignore = true)
    FileSignedUrlResponse toFileSignedUrlResponse(StoredFile storedFile);
}
